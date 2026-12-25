package com.anadcurukovic.berylux.core.domain

import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import com.anadcurukovic.berylux.core.domain.repository.GoogleAccountRepository
import com.anadcurukovic.berylux.core.domain.repository.ProfileRepository
import com.anadcurukovic.berylux.core.domain.repository.SettingsRepository
import com.anadcurukovic.berylux.core.domain.repository.TimeSource
import com.anadcurukovic.berylux.core.model.AccountProof
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.FieldProblem
import com.anadcurukovic.berylux.core.model.NewAccount
import com.anadcurukovic.berylux.core.model.PhoneProfile
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import java.time.ZoneId
import java.time.ZoneOffset
import javax.inject.Inject
import kotlin.math.abs

/**
 * The checks the phone makes before it sends an email and a password. They are Berylux-API's own
 * limits: a form that passes here isn't turned back for its email or password.
 */
object AccountRules {
    const val MAX_EMAIL = 254
    const val MIN_PASSWORD = 10
    const val MAX_PASSWORD = 128

    // One @, something on each side and a dot after it, with no spaces: the API's own pattern.
    private val EMAIL = Regex("[^@\\s\\p{Cntrl}]+@[^@\\s\\p{Cntrl}]+\\.[^@\\s\\p{Cntrl}]+")

    /** The email as the API keeps it: trimmed, in lower case. */
    fun cleanEmail(email: String): String = email.trim().lowercase()

    fun emailProblem(email: String): FieldProblem? {
        val trimmed = email.trim()
        return when {
            trimmed.isEmpty() -> FieldProblem.MISSING
            trimmed.length > MAX_EMAIL -> FieldProblem.TOO_LONG
            !EMAIL.matches(trimmed) -> FieldProblem.INVALID
            else -> null
        }
    }

    /** Counted in characters, as the API counts them: an emoji is one, not two. Never trimmed. */
    fun passwordProblem(password: String): FieldProblem? {
        val length = password.codePointCount(0, password.length)
        return when {
            length == 0 -> FieldProblem.MISSING
            length < MIN_PASSWORD -> FieldProblem.TOO_SHORT
            length > MAX_PASSWORD -> FieldProblem.TOO_LONG
            else -> null
        }
    }

    /**
     * The phone's time zone as a name the API knows. A phone can sit on a bare offset like
     * `GMT+02:00`, which isn't a named zone. A whole-hour offset becomes its `Etc` zone. The sign
     * in those names is reversed by design: `Etc/GMT-2` is two hours ahead. Anything else goes
     * as it is.
     */
    fun zoneIdFor(zone: ZoneId): String {
        val offset = zone.normalized() as? ZoneOffset
        return when {
            zone.id in ZoneId.getAvailableZoneIds() || offset == null -> zone.id
            else -> etcZoneFor(offset) ?: zone.id
        }
    }

    /** The `Etc` zone for a whole-hour offset, or null when there's none. */
    private fun etcZoneFor(offset: ZoneOffset): String? {
        val hours = offset.totalSeconds / SECONDS_PER_HOUR
        return when {
            offset.totalSeconds % SECONDS_PER_HOUR != 0 || hours !in ETC_HOURS -> null
            hours == 0 -> "Etc/UTC"
            else -> "Etc/GMT${if (hours > 0) "-" else "+"}${abs(hours)}"
        }
    }

    private const val SECONDS_PER_HOUR = 3_600

    // The Etc zones run from 12 hours behind to 14 ahead.
    private val ETC_HOURS = -12..14
}

/**
 * Makes an account from the guest on this phone: the email and password typed, and the profile's
 * name, both seeds, the time zone and the hour the day starts now. Nothing else leaves the phone.
 */
class RegisterUseCase @Inject constructor(
    private val accounts: AccountRepository,
    private val profiles: ProfileRepository,
    private val settings: SettingsRepository,
    private val time: TimeSource,
) {
    suspend operator fun invoke(email: String, password: String): AccountResult {
        val phone = phoneProfile(profiles, settings, time)
        return accounts.register(
            NewAccount(
                email = AccountRules.cleanEmail(email),
                password = password,
                name = phone.name,
                sigilSeed = phone.sigilSeed,
                pickSeed = phone.pickSeed,
                timeZone = phone.timeZone,
                dayStartHour = phone.dayStartHour,
            ),
        )
    }
}

/**
 * Signs in to an account, and settles which file it keeps. The phone's profile goes with the
 * sign-in: the account takes it when the account takes this phone's file.
 */
class SignInUseCase @Inject constructor(
    private val accounts: AccountRepository,
    private val profiles: ProfileRepository,
    private val settings: SettingsRepository,
    private val time: TimeSource,
    private val google: GoogleAccountRepository,
) {
    suspend operator fun invoke(email: String, password: String): AccountResult =
        accounts.signIn(AccountRules.cleanEmail(email), password, phoneProfile(profiles, settings, time))

    /** With a token from Google's account sheet. The first time, the account is made from this phone's profile. */
    suspend fun withGoogle(idToken: String, email: String): AccountResult =
        google.signIn(idToken, AccountRules.cleanEmail(email), phoneProfile(profiles, settings, time))

    /** The account starts over with this phone's file, after the password just typed or Google again. */
    suspend fun keepThisPhones(proof: AccountProof): AccountResult =
        accounts.keepPhoneFile(proof, phoneProfile(profiles, settings, time))
}

/** The profile's name, both seeds, the time zone and the hour the day starts now. */
private suspend fun phoneProfile(
    profiles: ProfileRepository,
    settings: SettingsRepository,
    time: TimeSource,
): PhoneProfile {
    val profile = profiles.profile.filterNotNull().first()
    return PhoneProfile(
        name = profile.name,
        sigilSeed = profile.sigilSeed,
        pickSeed = profile.pickSeed,
        timeZone = AccountRules.zoneIdFor(time.zone()),
        dayStartHour = settings.settings.first().startHourAt(time.now()),
    )
}
