package com.anadcurukovic.berylux.core.data.sync

import com.anadcurukovic.berylux.core.database.dao.FileDao
import com.anadcurukovic.berylux.core.datastore.SettingsDataSource
import com.anadcurukovic.berylux.core.domain.FileRules
import com.anadcurukovic.berylux.core.domain.FileStep
import com.anadcurukovic.berylux.core.domain.repository.TimeSource
import com.anadcurukovic.berylux.core.model.AccountProof
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.PhoneProfile
import com.anadcurukovic.berylux.core.model.PullAnswer
import com.anadcurukovic.berylux.core.network.SyncServer
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton

/** The account side of a sign-in, as the settler needs it. The tokens stay in core:network. */
internal interface SignInSession {
    /** The account the tokens are for, the sign-in settled or not. */
    suspend fun accountId(): String?

    suspend fun reset(proof: AccountProof, phone: PhoneProfile): Reset

    /** The file question is settled: sync can run. */
    suspend fun decided()

    suspend fun signOut()
}

/** What a reset came to. [Done.keep] keeps the new pair and settles the question. */
internal sealed interface Reset {
    class Done(
        val account: String?,
        val cursor: Long,
        val fileStartedAt: Instant,
        val profileUpdatedAt: Instant,
        val keep: suspend () -> Unit,
    ) : Reset

    data class Failed(val result: AccountResult) : Reset
}

/**
 * Settles which file an account keeps once the phone is signed in, by [FileRules]. Until then the
 * sign-in is undecided and nothing syncs. The server is asked first: a call that fails leaves the
 * phone's file as it was. The phone's own step is one transaction, and the question is settled
 * last. A sign-in the app closed in between is ended at the next start.
 */
@Singleton
internal class FileSettler @Inject constructor(
    private val files: FileDao,
    private val server: SyncServer,
    private val session: SignInSession,
    private val settings: SettingsDataSource,
    private val time: TimeSource,
) {
    private data class Check(val account: String, val start: Instant, val accountHasFile: Boolean)

    private sealed interface Checked {
        data class Ok(val check: Check) : Checked

        data class Failed(val result: AccountResult) : Checked
    }

    /** The account's side, kept while "Two files, one detective" is open, or Google is asked again. */
    private var asked: Check? = null

    /**
     * Right after a sign-in went through. [proof] and [phone] are for a reset, if one is needed.
     * [proof] is null after a Google sign-in, which spent its token. A reset then needs another
     * one: the answer is [AccountResult.AskGoogle], and [keepPhones] takes it from there.
     */
    suspend fun settle(proof: AccountProof?, phone: PhoneProfile): AccountResult {
        val check = when (val checked = check()) {
            is Checked.Ok -> checked.check
            is Checked.Failed -> return giveUp(checked.result)
        }
        val step = FileRules.step(
            ownsIds = files.ownsIds(check.account) == true,
            keptStart = files.fileStart(check.account)?.let(::instantOrNull),
            serverStart = check.start,
            phoneHasFile = files.phoneHasFile(),
            accountHasFile = check.accountHasFile,
        )
        return when (step) {
            FileStep.CARRY_ON -> AccountResult.Done.also { session.decided() }
            FileStep.TAKE_ACCOUNTS -> takeAccounts(check)
            FileStep.SEND_PHONES -> startOver(check, proof, phone)
            FileStep.ASK -> AccountResult.TwoFiles.also { asked = check }
        }
    }

    /** An empty account takes this phone's file, without a question. A failure ends the sign-in. */
    private suspend fun startOver(check: Check, proof: AccountProof?, phone: PhoneProfile): AccountResult {
        if (proof == null) return AccountResult.AskGoogle.also { asked = check }
        val sent = sendPhones(check.account, proof, phone)
        return if (sent == AccountResult.Done) sent else giveUp(sent)
    }

    /** "Keep this phone's". A failure leaves the question open, with the phone as it was. */
    suspend fun keepPhones(proof: AccountProof, phone: PhoneProfile): AccountResult {
        val account = asked?.account ?: session.accountId() ?: return AccountResult.SignedOut
        return sendPhones(account, proof, phone).also { if (it == AccountResult.Done) asked = null }
    }

    /** "Keep the account's". A failure leaves the question open, with the phone as it was. */
    suspend fun keepAccounts(): AccountResult {
        val check = asked ?: when (val checked = check()) {
            is Checked.Ok -> checked.check
            is Checked.Failed -> return checked.result
        }
        return takeAccounts(check).also { asked = null }
    }

    /** Back on the question: signed out again, nothing changed. */
    suspend fun cancel() {
        asked = null
        session.signOut()
    }

    /**
     * A new account takes this phone's file. Ids that may have gone to another account's server are
     * replaced first, and everything waits to be sent again.
     */
    suspend fun afterRegister(result: AccountResult) {
        if (result != AccountResult.Done && result != AccountResult.NewAccount) return
        val account = session.accountId() ?: return
        if (files.phoneHasFile() && files.idsOwned()) {
            files.sendAsNew(account, cursor = 0, fileStart = null, profileAt = null)
        } else {
            files.own(account)
        }
        session.decided()
    }

    private suspend fun sendPhones(account: String, proof: AccountProof, phone: PhoneProfile): AccountResult =
        when (val reset = session.reset(proof, phone)) {
            is Reset.Done -> {
                files.sendAsNew(
                    account = reset.account ?: account,
                    cursor = reset.cursor,
                    fileStart = reset.fileStartedAt.toString(),
                    profileAt = reset.profileUpdatedAt,
                )
                reset.keep()
                AccountResult.Done
            }
            is Reset.Failed -> reset.result
        }

    private suspend fun takeAccounts(check: Check): AccountResult {
        val now = ProfileParts(settings.settings.first(), ProfileParts.zoneOf(time.zone()), false, null)
        files.takeAccounts(check.account, check.start.toString(), now.settingsLine)
        session.decided()
        return AccountResult.Done
    }

    /** The account's file start and whether it has a file, from a pull that brings no changes. */
    private suspend fun check(): Checked {
        val account = session.accountId() ?: return Checked.Failed(AccountResult.SignedOut)
        return when (val answer = server.pull(after = Long.MAX_VALUE)) {
            is PullAnswer.Page -> {
                val start = answer.page.fileStartedAt
                if (start == null) {
                    Checked.Failed(AccountResult.ServerTrouble)
                } else {
                    Checked.Ok(Check(account, start, answer.page.hasFile == true))
                }
            }
            PullAnswer.SignedOut -> Checked.Failed(AccountResult.SignedOut)
            is PullAnswer.TooMany -> Checked.Failed(AccountResult.TooManyTries(answer.waitSeconds))
            PullAnswer.NoConnection -> Checked.Failed(AccountResult.NoConnection)
            PullAnswer.ServerTrouble -> Checked.Failed(AccountResult.ServerTrouble)
        }
    }

    private suspend fun giveUp(result: AccountResult): AccountResult {
        asked = null
        session.signOut()
        return result
    }
}

private fun instantOrNull(text: String): Instant? = try {
    Instant.parse(text)
} catch (_: DateTimeParseException) {
    null
}
