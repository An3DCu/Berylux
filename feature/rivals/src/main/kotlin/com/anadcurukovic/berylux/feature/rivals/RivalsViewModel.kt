package com.anadcurukovic.berylux.feature.rivals

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anadcurukovic.berylux.core.domain.RivalBoard
import com.anadcurukovic.berylux.core.domain.RivalBoardUseCase
import com.anadcurukovic.berylux.core.domain.repository.BoardRepository
import com.anadcurukovic.berylux.core.model.BoardAnswer
import com.anadcurukovic.berylux.core.model.OnlineBoard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class RivalsTab { BOTS, DETECTIVES }

/** The online board as the Detectives tab has it. */
sealed interface DetectivesBoard {
    data object Loading : DetectivesBoard

    data class Shown(val board: OnlineBoard) : DetectivesBoard

    data object NoConnection : DetectivesBoard

    data class TooMany(val waitSeconds: Long) : DetectivesBoard

    data object ServerTrouble : DetectivesBoard
}

/** The Detectives tab: the switch and the board. */
data class Detectives(val onBoard: Boolean, val board: DetectivesBoard)

sealed interface RivalsUiState {
    data object Loading : RivalsUiState

    /** [detectives] is null for a guest or a build without a server: the bots alone, with no tabs. */
    data class Content(
        val board: RivalBoard,
        val tab: RivalsTab = RivalsTab.BOTS,
        val detectives: Detectives? = null,
    ) : RivalsUiState

    data object Error : RivalsUiState
}

/** This week's boards: you and the five bots, and the online board for a signed-in player. */
@HiltViewModel
class RivalsViewModel @Inject constructor(
    board: RivalBoardUseCase,
    private val online: BoardRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val tab = MutableStateFlow(savedState[TAB] ?: RivalsTab.BOTS)
    private val shown = MutableStateFlow<DetectivesBoard>(DetectivesBoard.Loading)
    private var loading: Job? = null

    val uiState: StateFlow<RivalsUiState> = combine(board(), online.onBoard, tab, shown) { bots, onBoard, tab, shown ->
        val detectives = onBoard?.let { Detectives(it, shown) }
        RivalsUiState.Content(bots, if (detectives == null) RivalsTab.BOTS else tab, detectives) as RivalsUiState
    }
        .catch { emit(RivalsUiState.Error) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RivalsUiState.Loading)

    init {
        // No board (a guest, or signed out) forgets the last one and goes back to the bots. A board
        // that comes back loads only once its tab is open.
        viewModelScope.launch {
            online.onBoard.map { it != null }.distinctUntilChanged().collect { hasBoard ->
                if (!hasBoard) {
                    loading?.cancel()
                    shown.value = DetectivesBoard.Loading
                    tab.value = RivalsTab.BOTS
                    savedState[TAB] = RivalsTab.BOTS
                } else if (tab.value == RivalsTab.DETECTIVES) {
                    load(sendFirst = true)
                }
            }
        }
    }

    /** Opening the Detectives tab sends what waits, then loads the board, each time. */
    fun onTab(next: RivalsTab) {
        tab.value = next
        savedState[TAB] = next
        if (next == RivalsTab.DETECTIVES) load(sendFirst = true)
    }

    /**
     * The switch is saved and sent, then the board loads again with or without you. The switch
     * never waits for the send: with no connection that takes as long as the connection's timeout.
     */
    fun onBoardSwitch(on: Boolean) {
        viewModelScope.launch {
            online.setOnBoard(on)
            load()
        }
    }

    // A board already shown stays while the next one loads. After a flip the switch has just
    // been sent: the board loads without sending again.
    private fun load(sendFirst: Boolean = false) {
        loading?.cancel()
        loading = viewModelScope.launch {
            if (shown.value !is DetectivesBoard.Shown) shown.value = DetectivesBoard.Loading
            if (sendFirst) online.sendWaiting()
            shown.value = when (val answer = online.board()) {
                is BoardAnswer.Shown -> DetectivesBoard.Shown(answer.board)
                is BoardAnswer.TooMany -> DetectivesBoard.TooMany(answer.waitSeconds)
                BoardAnswer.NoConnection -> DetectivesBoard.NoConnection
                BoardAnswer.ServerTrouble -> DetectivesBoard.ServerTrouble
                // A sign-out takes the tab away with the account. A 401 that stands with the tokens
                // kept (the refresh couldn't reach the server) reads as trouble, not a wait forever.
                BoardAnswer.SignedOut -> DetectivesBoard.ServerTrouble
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val TAB = "tab"
    }
}
