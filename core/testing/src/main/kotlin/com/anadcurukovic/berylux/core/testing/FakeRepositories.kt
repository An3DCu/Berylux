package com.anadcurukovic.berylux.core.testing

import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import com.anadcurukovic.berylux.core.domain.repository.AchievementRepository
import com.anadcurukovic.berylux.core.domain.repository.BoardRepository
import com.anadcurukovic.berylux.core.domain.repository.CaseRepository
import com.anadcurukovic.berylux.core.domain.repository.ChallengeRepository
import com.anadcurukovic.berylux.core.domain.repository.GoogleAccountRepository
import com.anadcurukovic.berylux.core.domain.repository.ProfileRepository
import com.anadcurukovic.berylux.core.domain.repository.SettingsRepository
import com.anadcurukovic.berylux.core.domain.repository.TimeSource
import com.anadcurukovic.berylux.core.model.AccountProof
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.BoardAnswer
import com.anadcurukovic.berylux.core.model.Case
import com.anadcurukovic.berylux.core.model.CaseFile
import com.anadcurukovic.berylux.core.model.CaseStatus
import com.anadcurukovic.berylux.core.model.Category
import com.anadcurukovic.berylux.core.model.Challenge
import com.anadcurukovic.berylux.core.model.Difficulty
import com.anadcurukovic.berylux.core.model.MY_CASES_CATEGORY_ID
import com.anadcurukovic.berylux.core.model.MotionMode
import com.anadcurukovic.berylux.core.model.NewAccount
import com.anadcurukovic.berylux.core.model.PhoneProfile
import com.anadcurukovic.berylux.core.model.Profile
import com.anadcurukovic.berylux.core.model.ThemeMode
import com.anadcurukovic.berylux.core.model.UserSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/*
 * In-memory repositories for ViewModel and rule tests. They behave like the offline ones:
 * the same Flows, the same "only while open" and "only custom" rules.
 */

class FakeProfileRepository(initial: Profile? = null) : ProfileRepository {
    private val state = MutableStateFlow(initial)
    override val profile: Flow<Profile?> = state

    override suspend fun createGuest(name: String, pickSeed: Long): Profile {
        val created = Profile(id = 1, name = name, lux = 0, pickSeed = pickSeed, createdAt = Instant.EPOCH)
        state.value = created
        return created
    }

    override suspend fun rename(profileId: Long, name: String) = state.update { it?.copy(name = name) }

    override suspend fun setSigilSeed(profileId: Long, seed: Long) {
        state.update { it?.copy(sigilSeed = seed) }
    }

    override suspend fun addLux(profileId: Long, amount: Int) = state.update { it?.copy(lux = it.lux + amount) }

    /** For the fake cases: the same floor at 0 as the database. */
    internal fun changeLux(profileId: Long, amount: Int) = state.update { profile ->
        if (profile == null || profile.id != profileId) {
            profile
        } else {
            profile.copy(lux = (profile.lux + amount).coerceAtLeast(0))
        }
    }
}

class FakeChallengeRepository(
    categories: List<Category> = emptyList(),
    challenges: List<Challenge> = emptyList(),
) : ChallengeRepository {
    private val categoryState = MutableStateFlow(categories)
    private val challengeState = MutableStateFlow(challenges)

    /** Called with the id of a deleted challenge. The fake cases go with it. */
    internal var onDeleted: (Long) -> Unit = {}

    override val categories: Flow<List<Category>> = categoryState
    override val challenges: Flow<List<Challenge>> = challengeState

    override fun challengesIn(categoryId: Long): Flow<List<Challenge>> =
        challengeState.map { list -> list.filter { it.categoryId == categoryId } }

    override suspend fun challenge(id: Long): Challenge? = challengeState.value.firstOrNull { it.id == id }

    override suspend fun addCustom(title: String, description: String): Long {
        val id = (challengeState.value.maxOfOrNull { it.id } ?: 0) + 1
        challengeState.update {
            it + Challenge(id, MY_CASES_CATEGORY_ID, title, description, Difficulty.EASY, isCustom = true)
        }
        return id
    }

    override suspend fun updateCustom(id: Long, title: String, description: String): Boolean {
        if (challengeState.value.none { it.id == id && it.isCustom }) return false
        challengeState.update { list ->
            list.map { if (it.id == id) it.copy(title = title, description = description) else it }
        }
        return true
    }

    override suspend fun deleteCustom(id: Long): Boolean {
        val target = challengeState.value.firstOrNull { it.id == id }
        if (target == null || !target.isCustom) return false
        challengeState.update { list -> list.filterNot { it.id == id } }
        onDeleted(id)
        return true
    }
}

class FakeCaseRepository(
    private val challenges: FakeChallengeRepository,
    private val profiles: FakeProfileRepository = FakeProfileRepository(),
) : CaseRepository {
    private val cases = MutableStateFlow(emptyList<Pair<Long, Case>>())
    private var nextId = 1L

    init {
        challenges.onDeleted = { id -> cases.update { list -> list.filterNot { it.second.challengeId == id } } }
    }

    override fun caseFiles(profileId: Long): Flow<List<CaseFile>> =
        combine(cases, challenges.challenges) { all, challengeList ->
            all.filter { it.first == profileId }
                .map { it.second }
                .sortedByDescending { it.acceptedAt }
                .map { case -> CaseFile(case, challengeList.first { it.id == case.challengeId }) }
        }

    override fun caseFilesAcceptedOn(profileId: Long, day: LocalDate): Flow<List<CaseFile>> =
        caseFiles(profileId).map { list -> list.filter { it.case.acceptedOn == day }.sortedBy { it.case.acceptedAt } }

    override fun closedDays(profileId: Long): Flow<List<LocalDate>> = cases.map { all ->
        all.filter { it.first == profileId && it.second.status == CaseStatus.CLOSED }
            .mapNotNull { it.second.closedOn }
            .distinct()
            .sorted()
    }

    override suspend fun accept(
        profileId: Long,
        challengeId: Long,
        isDaily: Boolean,
        at: Instant,
        on: LocalDate,
    ): Long {
        val id = nextId++
        val case = Case(id, challengeId, CaseStatus.OPEN, isDaily, acceptedAt = at, acceptedOn = on)
        cases.update { it + (profileId to case) }
        return id
    }

    override suspend fun close(caseId: Long, at: Instant, on: LocalDate, luxEarned: Int): Boolean =
        changeIfOpen(caseId, luxChange = luxEarned) {
            it.copy(status = CaseStatus.CLOSED, closedAt = at, closedOn = on, luxEarned = luxEarned)
        }

    override suspend fun drop(caseId: Long, penalty: Int): Boolean =
        changeIfOpen(caseId, luxChange = -penalty) { it.copy(status = CaseStatus.DROPPED) }

    override suspend fun markColdBefore(profileId: Long, day: LocalDate): Int {
        val goingCold = cases.value.filter { (owner, case) ->
            owner == profileId && case.status == CaseStatus.OPEN && case.acceptedOn.isBefore(day)
        }
        cases.update { list ->
            list.map { if (it in goingCold) it.first to it.second.copy(status = CaseStatus.COLD) else it }
        }
        return goingCold.size
    }

    private fun changeIfOpen(caseId: Long, luxChange: Int, change: (Case) -> Case): Boolean {
        val found = cases.value.firstOrNull { it.second.id == caseId && it.second.status == CaseStatus.OPEN }
            ?: return false
        cases.update { list -> list.map { if (it === found) it.first to change(it.second) else it } }
        profiles.changeLux(found.first, luxChange)
        return true
    }
}

class FakeAchievementRepository : AchievementRepository {
    private val unlocks = MutableStateFlow(emptyMap<Long, Map<String, Instant>>())

    override fun unlocked(profileId: Long): Flow<Map<String, Instant>> = unlocks.map { it[profileId].orEmpty() }

    override suspend fun unlock(profileId: Long, key: String, at: Instant): Boolean {
        val current = unlocks.value[profileId].orEmpty()
        if (key in current) return false
        unlocks.update { it + (profileId to current + (key to at)) }
        return true
    }
}

class FakeSettingsRepository(initial: UserSettings = UserSettings()) : SettingsRepository {
    private val state = MutableStateFlow(initial)
    override val settings: Flow<UserSettings> = state

    override suspend fun setDayStartHour(hour: Int) = state.update { it.copy(dayStartHour = hour) }

    override suspend fun scheduleDayStartHour(current: Int, next: Int?, from: Instant?) = state.update {
        val waiting = next != null && from != null
        it.copy(
            dayStartHour = current,
            nextDayStartHour = next.takeIf { waiting },
            nextHourFrom = from.takeIf { waiting },
        )
    }

    override suspend fun setTheme(theme: ThemeMode) = state.update { it.copy(theme = theme) }

    override suspend fun setEffectsLevel(level: Int) = state.update { it.copy(effectsLevel = level) }

    override suspend fun setMotion(motion: MotionMode) = state.update { it.copy(motion = motion) }

    override suspend fun setReminderOn(on: Boolean) = state.update { it.copy(reminderOn = on) }

    override suspend fun setReminderTime(time: LocalTime) =
        state.update { it.copy(reminderTime = time.withSecond(0).withNano(0)) }

    override suspend fun answerReminderOffer(yes: Boolean) =
        state.update { it.copy(reminderAsked = true, reminderOn = it.reminderOn || yes) }

    private val seenAt = MutableStateFlow(Instant.EPOCH)
    override val achievementsSeenAt: Flow<Instant> = seenAt

    override suspend fun markAchievementsSeen(at: Instant) {
        seenAt.value = at
    }
}

/**
 * An account server in memory. Every call answers [answer]. A [Done][AccountResult.Done] signs the
 * phone in with the email sent. While [hold] is set, calls wait for it, for tests of a busy form.
 */
@Suppress("TooManyFunctions") // Each function here is one of AccountRepository's: a fake implements them all.
class FakeAccountRepository(override val available: Boolean = true, signedInAs: String? = null) : AccountRepository {
    private val email = MutableStateFlow(signedInAs)
    override val signedInAs: Flow<String?> = email

    /** How many changes wait to be sent: set it to see the Account card's line. */
    val waiting = MutableStateFlow(0)
    override val waitingChanges: Flow<Int> = waiting

    var answer: AccountResult = AccountResult.Done
    var hold: CompletableDeferred<Unit>? = null

    /** Every account register was called with, in order. */
    val registered = mutableListOf<NewAccount>()

    /** Every email and password sign in was called with, in order. */
    val signIns = mutableListOf<Pair<String, String>>()

    /** A sign-in the app closed before it was settled: set it to see the Account card's line. */
    val unfinished = MutableStateFlow(false)
    override val signInUnfinished: Flow<Boolean> = unfinished

    /** What "Keep this phone's" and "Keep the account's" answer. */
    var fileAnswer: AccountResult = AccountResult.Done

    /** Each file kept, in order: "phone" with its password, or "account". */
    val kept = mutableListOf<String>()

    /** How many changes sending what waits leaves behind, or a sync that throws. */
    var leftAfterSending = 0
    var sendingThrows = false

    /** How many times what waits was sent, and how many unsettled sign-ins were ended at start. */
    var sends = 0
    var drops = 0

    override suspend fun register(account: NewAccount): AccountResult {
        registered += account
        return reply(account.email)
    }

    override suspend fun signIn(email: String, password: String, phone: PhoneProfile): AccountResult {
        signIns += email to password
        return reply(email)
    }

    override suspend fun keepPhoneFile(proof: AccountProof, phone: PhoneProfile): AccountResult {
        kept += "phone:${textOf(proof)}"
        hold?.await()
        return fileAnswer
    }

    override suspend fun keepAccountFile(): AccountResult {
        kept += "account"
        hold?.await()
        return fileAnswer
    }

    override suspend fun cancelSignIn() {
        email.value = null
    }

    override fun leaveSignIn() {
        email.value = null
    }

    override suspend fun sendWaiting(): Int {
        sends++
        hold?.await()
        check(!sendingThrows) { "the sync threw" }
        return leftAfterSending
    }

    override suspend fun dropUnfinishedSignIn() {
        drops++
    }

    /** Like the network layer: the tokens go whatever the server says. */
    override suspend fun signOut(): AccountResult {
        hold?.await()
        email.value = null
        return AccountResult.Done
    }

    /** Every password delete was called with, in order, or "google:" and the token. */
    val deletes = mutableListOf<String>()

    /** A done delete, or a refresh token that stopped working, leaves the phone a guest. */
    override suspend fun deleteAccount(proof: AccountProof): AccountResult {
        deletes += textOf(proof)
        hold?.await()
        if (answer == AccountResult.Done || answer == AccountResult.SignedOut) email.value = null
        return answer
    }

    /** Signed in by a done answer, and while the file question is open. */
    internal suspend fun reply(sent: String): AccountResult {
        hold?.await()
        if (answer in SIGNED_IN) email.value = sent
        return answer
    }

    private fun textOf(proof: AccountProof): String = when (proof) {
        is AccountProof.Password -> proof.text
        is AccountProof.GoogleToken -> "google:${proof.idToken}"
    }

    private companion object {
        val SIGNED_IN =
            setOf(AccountResult.Done, AccountResult.NewAccount, AccountResult.TwoFiles, AccountResult.AskGoogle)
    }
}

/** Google sign-in over [accounts], which answers it and holds who is signed in. */
class FakeGoogleAccountRepository(
    private val accounts: FakeAccountRepository,
    override val clientId: String? = "test-client",
    signedIn: Boolean = false,
) : GoogleAccountRepository {
    override val signedIn: Flow<Boolean> = MutableStateFlow(signedIn)

    /** Every token sign in was called with, and the email that came with it, in order. */
    val signIns = mutableListOf<Pair<String, String>>()

    override suspend fun signIn(idToken: String, email: String, phone: PhoneProfile): AccountResult {
        signIns += idToken to email
        return accounts.reply(email)
    }
}

/** A clock that only moves when a test moves it. Safe to move from the test thread while the app reads it. */
class FakeTimeSource(
    @Volatile var instant: Instant = Instant.parse("2026-11-06T12:00:00Z"),
    @Volatile var zoneId: ZoneId = ZoneId.of("Europe/Sarajevo"),
) : TimeSource {
    override fun now(): Instant = instant

    override fun zone(): ZoneId = zoneId
}

/** The online board. [onBoardFlow] null is a guest; [answers] are taken in turn, the last one kept. */
class FakeBoardRepository(onBoard: Boolean? = null) : BoardRepository {
    val onBoardFlow = MutableStateFlow(onBoard)
    override val onBoard: Flow<Boolean?> = onBoardFlow

    val answers = ArrayDeque<BoardAnswer>()
    var hold: CompletableDeferred<Unit>? = null

    /** How many times the board was asked for. */
    var looks = 0

    /** Every switch saved, in order. */
    val switched = mutableListOf<Boolean>()

    override suspend fun board(): BoardAnswer {
        looks++
        events += "look"
        hold?.await()
        return if (answers.size > 1) answers.removeFirst() else answers.firstOrNull() ?: BoardAnswer.ServerTrouble
    }

    override suspend fun setOnBoard(on: Boolean) {
        switched += on
        onBoardFlow.value = on
        events += "switch"
    }

    /** What the board asked for, in order: "send", "look" or "switch". */
    val events = mutableListOf<String>()

    override suspend fun sendWaiting() {
        events += "send"
    }
}
