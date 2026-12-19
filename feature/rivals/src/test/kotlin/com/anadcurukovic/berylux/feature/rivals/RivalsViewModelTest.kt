package com.anadcurukovic.berylux.feature.rivals

import androidx.lifecycle.SavedStateHandle
import com.anadcurukovic.berylux.core.domain.RivalBoardUseCase
import com.anadcurukovic.berylux.core.model.BoardAnswer
import com.anadcurukovic.berylux.core.model.Detective
import com.anadcurukovic.berylux.core.model.OnlineBoard
import com.anadcurukovic.berylux.core.model.Profile
import com.anadcurukovic.berylux.core.model.Rival
import com.anadcurukovic.berylux.core.testing.FakeBoardRepository
import com.anadcurukovic.berylux.core.testing.FakeCaseRepository
import com.anadcurukovic.berylux.core.testing.FakeChallengeRepository
import com.anadcurukovic.berylux.core.testing.FakeProfileRepository
import com.anadcurukovic.berylux.core.testing.FakeSettingsRepository
import com.anadcurukovic.berylux.core.testing.FakeTimeSource
import com.anadcurukovic.berylux.core.testing.MainDispatcherRule
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class RivalsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val week = LocalDate.of(2026, 12, 14)
    private val marlowe = Detective(1, "Marlowe", 7, 412, isYou = false)
    private val withoutYou = BoardAnswer.Shown(OnlineBoard(week, listOf(marlowe), yours = null))
    private val withYou = BoardAnswer.Shown(
        OnlineBoard(week, listOf(marlowe, Detective(2, "Sam", 9, 40, isYou = true)), Detective(2, "Sam", 9, 40, true)),
    )

    private fun TestScope.viewModel(online: FakeBoardRepository, saved: SavedStateHandle = SavedStateHandle()) =
        RivalsViewModel(bots(), online, saved).also { viewModel ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        }

    private fun bots(): RivalBoardUseCase {
        val profiles = FakeProfileRepository(
            Profile(id = 1, name = "Sam", lux = 0, pickSeed = 42, createdAt = Instant.parse("2026-01-01T12:00:00Z")),
        )
        return RivalBoardUseCase(
            profiles,
            FakeCaseRepository(FakeChallengeRepository(), profiles),
            FakeSettingsRepository(),
            FakeTimeSource(Instant.parse("2026-11-06T14:00:00Z")),
        )
    }

    private fun RivalsViewModel.content() = uiState.value as RivalsUiState.Content

    @Test
    fun `the board shows you and every bot`() = runTest {
        val content = viewModel(FakeBoardRepository()).content()

        assertThat(content.board.rows.mapNotNull { it.rival }).containsExactlyElementsIn(Rival.entries)
        assertThat(content.board.rows.count { it.isYou }).isEqualTo(1)
        assertThat(content.board.place).isIn(1..6)
        // A guest has the bots alone, with no tabs.
        assertThat(content.detectives).isNull()
    }

    @Test
    fun `a signed-in player opens on the bots, and the board loads each time its tab opens`() = runTest {
        val online = FakeBoardRepository(onBoard = false).apply { answers += withoutYou }
        val viewModel = viewModel(online)

        assertThat(viewModel.content().tab).isEqualTo(RivalsTab.BOTS)
        assertThat(viewModel.content().detectives).isEqualTo(Detectives(false, DetectivesBoard.Loading))
        assertThat(online.looks).isEqualTo(0)

        viewModel.onTab(RivalsTab.DETECTIVES)
        assertThat(viewModel.content().tab).isEqualTo(RivalsTab.DETECTIVES)
        assertThat(viewModel.content().detectives!!.board).isEqualTo(DetectivesBoard.Shown(withoutYou.board))

        viewModel.onTab(RivalsTab.BOTS)
        viewModel.onTab(RivalsTab.DETECTIVES)
        assertThat(online.looks).isEqualTo(2)
    }

    @Test
    fun `no connection, too many tries, an odd answer and a 401 that stands each have their line`() = runTest {
        val online = FakeBoardRepository(onBoard = true).apply {
            answers += listOf(
                BoardAnswer.NoConnection,
                BoardAnswer.TooMany(120),
                BoardAnswer.ServerTrouble,
                BoardAnswer.SignedOut,
            )
        }
        val viewModel = viewModel(online)
        val seen = List(4) {
            viewModel.onTab(RivalsTab.DETECTIVES)
            viewModel.content().detectives!!.board
        }

        assertThat(seen).containsExactly(
            DetectivesBoard.NoConnection,
            DetectivesBoard.TooMany(120),
            DetectivesBoard.ServerTrouble,
            // A 401 that stands while the tokens are kept: the refresh couldn't reach the server.
            DetectivesBoard.ServerTrouble,
        ).inOrder()
    }

    @Test
    fun `the switch is saved and sent, then the board loads again`() = runTest {
        val online = FakeBoardRepository(onBoard = false).apply { answers += listOf(withoutYou, withYou) }
        val viewModel = viewModel(online)
        viewModel.onTab(RivalsTab.DETECTIVES)

        viewModel.onBoardSwitch(true)

        assertThat(online.switched).containsExactly(true)
        assertThat(online.looks).isEqualTo(2)
        val detectives = viewModel.content().detectives!!
        assertThat(detectives.onBoard).isTrue()
        assertThat(detectives.board).isEqualTo(DetectivesBoard.Shown(withYou.board))
    }

    @Test
    fun `opening the tab sends what waits before the board loads, and a flip loads without sending again`() =
        runTest {
            val online = FakeBoardRepository(onBoard = true).apply { answers += withYou }
            val viewModel = viewModel(online)

            viewModel.onTab(RivalsTab.DETECTIVES)
            viewModel.onBoardSwitch(false)

            assertThat(online.events).containsExactly("send", "look", "switch", "look").inOrder()
        }

    @Test
    fun `signing out takes the tab away and forgets the board, and signing in again opens on the bots`() =
        runTest {
            val online = FakeBoardRepository(onBoard = true).apply { answers += withYou }
            val viewModel = viewModel(online)
            viewModel.onTab(RivalsTab.DETECTIVES)

            online.onBoardFlow.value = null
            assertThat(viewModel.content().tab).isEqualTo(RivalsTab.BOTS)
            assertThat(viewModel.content().detectives).isNull()

            online.onBoardFlow.value = false
            assertThat(viewModel.content().tab).isEqualTo(RivalsTab.BOTS)
            assertThat(viewModel.content().detectives).isEqualTo(Detectives(false, DetectivesBoard.Loading))
            assertThat(online.looks).isEqualTo(1)
        }

    @Test
    fun `a guest whose saved tab was the detectives opens on the bots, without asking the server`() = runTest {
        val online = FakeBoardRepository(onBoard = null)

        val viewModel = viewModel(online, SavedStateHandle(mapOf("tab" to RivalsTab.DETECTIVES)))

        assertThat(viewModel.content().tab).isEqualTo(RivalsTab.BOTS)
        assertThat(online.looks).isEqualTo(0)
    }

    @Test
    fun `the open tab comes back when the screen is made again, and loads its board`() = runTest {
        val online = FakeBoardRepository(onBoard = true).apply { answers += withYou }

        val viewModel = viewModel(online, SavedStateHandle(mapOf("tab" to RivalsTab.DETECTIVES)))

        assertThat(viewModel.content().tab).isEqualTo(RivalsTab.DETECTIVES)
        assertThat(online.looks).isEqualTo(1)
    }
}
