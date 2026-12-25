package com.anadcurukovic.berylux.core.google

/** What Google's account sheet came to. */
sealed interface GoogleAnswer {
    /** The player picked an account. The API takes [idToken] once. */
    class Picked(val idToken: String, val email: String) : GoogleAnswer

    /** The player closed the sheet. */
    data object Closed : GoogleAnswer

    /** Google couldn't answer, or isn't on this phone. */
    data object Failed : GoogleAnswer
}
