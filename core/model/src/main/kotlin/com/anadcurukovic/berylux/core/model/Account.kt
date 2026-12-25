package com.anadcurukovic.berylux.core.model

/** A new account: the email and password, and the guest's profile it starts from. */
data class NewAccount(
    val email: String,
    val password: String,
    val name: String,
    val sigilSeed: Long,
    val pickSeed: Long,
    val timeZone: String,
    val dayStartHour: Int,
)

/** The phone's profile as the API takes it: at register, and when the account takes this phone's file. */
data class PhoneProfile(
    val name: String,
    val sigilSeed: Long,
    val pickSeed: Long,
    val timeZone: String,
    val dayStartHour: Int,
)

/**
 * Proof that it's still the player, for a delete and for starting the account over: the password,
 * or a Google ID token from picking the account again. The API takes each token once.
 */
sealed interface AccountProof {
    class Password(val text: String) : AccountProof

    class GoogleToken(val idToken: String) : AccountProof
}

/** How the phone got signed in, for the message Settings shows afterwards. */
enum class SignedInBy {
    REGISTER,
    SIGN_IN,
}

/** A field the server can find wrong. */
enum class AccountField {
    EMAIL,
    PASSWORD,
    NAME,
    TIME_ZONE,
    DAY_START_HOUR,
    OTHER,
}

/** What's wrong with a field. Anything the app doesn't know yet reads as [INVALID]. */
enum class FieldProblem {
    MISSING,
    INVALID,
    TOO_SHORT,
    TOO_LONG,
    EMPTY,
}

/** What the server answered to a sign-in, a register, a sign-out or a delete. */
sealed interface AccountResult {
    data object Done : AccountResult

    data class Invalid(val problems: Map<AccountField, FieldProblem>) : AccountResult

    /** An account has this email. For Google, another Google account. */
    data object EmailUnavailable : AccountResult

    /** Google only: the account is new, made from this phone's profile. */
    data object NewAccount : AccountResult

    /** Google only: the email has a password account. The two are never joined. */
    data object EmailHasPassword : AccountResult

    /** The API turned the Google token away: not good, used before, or another account's. */
    data object GoogleRefused : AccountResult

    /**
     * Google only: the account is empty and takes this phone's file, which needs another Google
     * token. The sign-in stays undecided until one comes or it's cancelled.
     */
    data object AskGoogle : AccountResult

    /** Log in: the same for a wrong password and an unknown email. Delete: the password is wrong. */
    data object WrongCredentials : AccountResult

    data class TooManyTries(val waitSeconds: Long) : AccountResult

    /** The refresh token stopped working. The phone is signed out and plays on as a guest. */
    data object SignedOut : AccountResult

    data object NoConnection : AccountResult

    /** The server answered with something the app can't use. */
    data object ServerTrouble : AccountResult

    /** This build has no server to talk to. */
    data object NoServer : AccountResult

    /** Sign in: this phone and the account each have a file. The player keeps one. */
    data object TwoFiles : AccountResult
}
