package com.anadcurukovic.berylux.core.data.sync

import com.anadcurukovic.berylux.core.model.AccountProof
import com.anadcurukovic.berylux.core.model.PhoneProfile
import com.anadcurukovic.berylux.core.network.AccountsDataSource
import com.anadcurukovic.berylux.core.network.ResetOutcome
import com.anadcurukovic.berylux.core.network.SignInFile
import javax.inject.Inject

/** [SignInSession] on Berylux-API. */
internal class NetworkSignInSession @Inject constructor(
    private val source: AccountsDataSource,
    private val file: SignInFile,
) : SignInSession {
    override suspend fun accountId(): String? = file.accountId()

    override suspend fun reset(proof: AccountProof, phone: PhoneProfile): Reset =
        when (val outcome = file.reset(proof, phone)) {
            is ResetOutcome.Done -> outcome.done.let { done ->
                Reset.Done(done.account, done.cursor, done.fileStartedAt, done.profileUpdatedAt, keep = done::keep)
            }
            is ResetOutcome.Failed -> Reset.Failed(outcome.result)
        }

    override suspend fun decided() = file.decided()

    override suspend fun signOut() {
        source.logOut()
    }
}
