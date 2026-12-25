package com.anadcurukovic.berylux.core.domain.repository

import com.anadcurukovic.berylux.core.model.AccountProof
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.BoardAnswer
import com.anadcurukovic.berylux.core.model.CaseFile
import com.anadcurukovic.berylux.core.model.Category
import com.anadcurukovic.berylux.core.model.Challenge
import com.anadcurukovic.berylux.core.model.Difficulty
import com.anadcurukovic.berylux.core.model.MotionMode
import com.anadcurukovic.berylux.core.model.NewAccount
import com.anadcurukovic.berylux.core.model.PhoneProfile
import com.anadcurukovic.berylux.core.model.Profile
import com.anadcurukovic.berylux.core.model.ThemeMode
import com.anadcurukovic.berylux.core.model.UserSettings
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/*
 * What the rest of the app may ask for, with no word about where it's stored. The offline
 * versions in core:data use Room and DataStore; tests use the fakes in core:testing.
 */

interface ProfileRepository {
    /** The player's profile, or null before the first launch has made one. */
    val profile: Flow<Profile?>

    /**
     * [pickSeed] drives the daily pick and the rivals; the sigil starts from it too. The welcome
     * screen can show the sigil first.
     */
    suspend fun createGuest(name: String, pickSeed: Long): Profile

    suspend fun rename(profileId: Long, name: String)

    /** A new sigil. The pick seed stays. The day's picks and the rivals don't change. */
    suspend fun setSigilSeed(profileId: Long, seed: Long)

    suspend fun addLux(profileId: Long, amount: Int)
}

interface ChallengeRepository {
    val categories: Flow<List<Category>>

    val challenges: Flow<List<Challenge>>

    fun challengesIn(categoryId: Long): Flow<List<Challenge>>

    suspend fun challenge(id: Long): Challenge?

    /**
     * Custom challenges always go in "My cases". They have no difficulty: the column can't be
     * empty. They're stored as [Difficulty.EASY], which no screen or rule ever reads.
     */
    suspend fun addCustom(title: String, description: String): Long

    /** Changes a custom challenge's title and description. False when it isn't custom or doesn't exist. */
    suspend fun updateCustom(id: Long, title: String, description: String): Boolean

    /** Deletes a custom challenge and its cases. False when it isn't custom or doesn't exist. */
    suspend fun deleteCustom(id: Long): Boolean
}

interface CaseRepository {
    fun caseFiles(profileId: Long): Flow<List<CaseFile>>

    fun caseFilesAcceptedOn(profileId: Long, day: LocalDate): Flow<List<CaseFile>>

    /** The game days with at least one closed case, oldest first. */
    fun closedDays(profileId: Long): Flow<List<LocalDate>>

    suspend fun accept(profileId: Long, challengeId: Long, isDaily: Boolean, at: Instant, on: LocalDate): Long

    /**
     * Closes an open case and adds [luxEarned] to its profile, both or neither.
     * False when the case isn't open any more.
     */
    suspend fun close(caseId: Long, at: Instant, on: LocalDate, luxEarned: Int): Boolean

    /**
     * Drops an open case and takes [penalty] Lux from its profile, both or neither. Lux never
     * goes below 0. False when the case isn't open any more.
     */
    suspend fun drop(caseId: Long, penalty: Int): Boolean

    /** Cases still open from a day before [day] go cold. Returns how many did. */
    suspend fun markColdBefore(profileId: Long, day: LocalDate): Int
}

interface AchievementRepository {
    /** The keys of the achievements the profile has unlocked, with when each one was. */
    fun unlocked(profileId: Long): Flow<Map<String, Instant>>

    /** False when it was already unlocked. */
    suspend fun unlock(profileId: Long, key: String, at: Instant): Boolean
}

interface SettingsRepository {
    val settings: Flow<UserSettings>

    suspend fun setDayStartHour(hour: Int)

    /** The start hour now, and [next] from [from] on; both null clear a waiting change. */
    suspend fun scheduleDayStartHour(current: Int, next: Int?, from: Instant?)

    suspend fun setTheme(theme: ThemeMode)

    suspend fun setEffectsLevel(level: Int)

    suspend fun setMotion(motion: MotionMode)

    suspend fun setReminderOn(on: Boolean)

    suspend fun setReminderTime(time: LocalTime)

    /** The player's answer to the offer in Cases: yes turns the reminder on. Either way it's never offered again. */
    suspend fun answerReminderOffer(yes: Boolean)

    /** When the player last looked at Progress; unlocks after it are new. The epoch before the first look. */
    val achievementsSeenAt: Flow<Instant>

    suspend fun markAchievementsSeen(at: Instant)
}

/** The player's account on Berylux-API. Everything else stays on the phone, signed in or not. */
interface AccountRepository {
    /** False in a build without a server: release builds until the API is hosted. */
    val available: Boolean

    /** The email the phone signed in with, or null for a guest. */
    val signedInAs: Flow<String?>

    /** How many of this phone's changes wait to be sent. Set-aside ones don't count. */
    val waitingChanges: Flow<Int>

    /** A sign-in the app closed before its file question was settled. Settings says so until the next one. */
    val signInUnfinished: Flow<Boolean>

    suspend fun register(account: NewAccount): AccountResult

    /**
     * Signs in and settles which file the account keeps, without asking when only one side has a
     * file. [AccountResult.TwoFiles] when both do: [keepPhoneFile], [keepAccountFile] or
     * [cancelSignIn] settles it.
     */
    suspend fun signIn(email: String, password: String, phone: PhoneProfile): AccountResult

    /** The account starts over with this phone's file, after [proof] that it's still the player. */
    suspend fun keepPhoneFile(proof: AccountProof, phone: PhoneProfile): AccountResult

    /** The account's file replaces this phone's. */
    suspend fun keepAccountFile(): AccountResult

    /** Back on "Two files, one detective": signed out again, nothing changed. */
    suspend fun cancelSignIn()

    /** The question's screen went without an answer: signed out again, nothing changed, in the background. */
    fun leaveSignIn()

    /** Sends what waits, now. Returns how many changes are still waiting after it. */
    suspend fun sendWaiting(): Int

    /**
     * At app start: a sign-in that never settled its file question is ended, and Settings says so.
     * So is one whose account doesn't own this phone's ids, from before the question existed.
     */
    suspend fun dropUnfinishedSignIn()

    /** Ends this phone's chain on the server and forgets the tokens, even with no connection. */
    suspend fun signOut(): AccountResult

    /** Deletes the account on the server. The phone keeps everything and plays on as a guest. */
    suspend fun deleteAccount(proof: AccountProof): AccountResult
}

/** The clock and the time zone, behind an interface so tests can set the time. */
interface TimeSource {
    fun now(): Instant

    fun zone(): ZoneId
}

/** Signing in with Google, beside [AccountRepository]'s email and password. */
interface GoogleAccountRepository {
    /** The app's Web client ID at Google. Null without one, and then "Continue with Google" isn't offered. */
    val clientId: String?

    /** Whether the signed-in account is a Google one, which has no password. */
    val signedIn: Flow<Boolean>

    /**
     * Signs in with a token from Google's account sheet, and settles the file as
     * [AccountRepository.signIn] does. [AccountResult.NewAccount] when that made the account, which
     * then takes this phone's file. [AccountResult.AskGoogle] when [AccountRepository.keepPhoneFile]
     * needs another token, or [AccountRepository.cancelSignIn] ends it.
     */
    suspend fun signIn(idToken: String, email: String, phone: PhoneProfile): AccountResult
}

/** The online board for a signed-in player. Guests and builds without a server have only the bots. */
interface BoardRepository {
    /**
     * Whether the signed-in player is on the board, or null when there's no board to show: a guest,
     * a sign-in not yet settled, or a build without a server.
     */
    val onBoard: Flow<Boolean?>

    /** This week's board, from the server. */
    suspend fun board(): BoardAnswer

    /** Saves the switch and sends it at once. One that can't go waits for the next sync. */
    suspend fun setOnBoard(on: Boolean)

    /**
     * Sends what waits on this phone, if anything does, before the board is opened: a switch
     * turned off while a send couldn't go leaves the board then, not at the next booked retry.
     */
    suspend fun sendWaiting()
}
