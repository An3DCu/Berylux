package com.anadcurukovic.berylux.core.domain

import java.time.Instant

/** What signing in does with this phone's file and the account's. */
enum class FileStep {
    /** The phone's ids are this account's, and its file hasn't been started over elsewhere. */
    CARRY_ON,

    /** The account has no file and the phone has one: the account starts over with the phone's. */
    SEND_PHONES,

    /** The phone has no file: it takes the account's, empty or not. */
    TAKE_ACCOUNTS,

    /** Both have a file: "Two files, one detective". */
    ASK,
}

/** The sign-in's one decision, as a table. */
object FileRules {
    /**
     * [ownsIds] says the phone's ids are this account's. [keptStart] is the file start the phone
     * kept for it, and [serverStart] the one the server says now. A start the phone never kept
     * counts as changed. "Has a file" means a case, an own challenge not deleted, or a commendation.
     */
    fun step(
        ownsIds: Boolean,
        keptStart: Instant?,
        serverStart: Instant,
        phoneHasFile: Boolean,
        accountHasFile: Boolean,
    ): FileStep = when {
        ownsIds && keptStart == serverStart -> FileStep.CARRY_ON
        phoneHasFile && accountHasFile -> FileStep.ASK
        phoneHasFile -> FileStep.SEND_PHONES
        else -> FileStep.TAKE_ACCOUNTS
    }
}
