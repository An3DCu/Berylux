package com.anadcurukovic.berylux.core.data

import com.anadcurukovic.berylux.core.data.sync.FileSettler
import com.anadcurukovic.berylux.core.domain.repository.GoogleAccountRepository
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.PhoneProfile
import com.anadcurukovic.berylux.core.network.GoogleAccounts
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** Google sign-in, through Berylux-API. The file question is [FileSettler]'s, the same one as by email. */
internal class NetworkGoogleAccountRepository @Inject constructor(
    private val source: GoogleAccounts,
    private val files: FileSettler,
) : GoogleAccountRepository {
    override val clientId: String? get() = source.googleClientId

    override val signedIn: Flow<Boolean> = source.withGoogle

    override suspend fun signIn(idToken: String, email: String, phone: PhoneProfile): AccountResult {
        val signedIn = source.signInWithGoogle(idToken, email, phone)
        if (signedIn == AccountResult.Done) return files.settle(proof = null, phone)
        return signedIn.also { files.afterRegister(it) }
    }
}
