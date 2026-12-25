package com.anadcurukovic.berylux.core.data

import com.anadcurukovic.berylux.core.data.sync.FileSettler
import com.anadcurukovic.berylux.core.data.sync.SyncOwner
import com.anadcurukovic.berylux.core.data.sync.Syncer
import com.anadcurukovic.berylux.core.database.dao.SyncDao
import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import com.anadcurukovic.berylux.core.model.AccountProof
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.NewAccount
import com.anadcurukovic.berylux.core.model.PhoneProfile
import com.anadcurukovic.berylux.core.network.AccountsDataSource
import com.anadcurukovic.berylux.core.network.SignInFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The account, through Berylux-API. The tokens stay inside core:network. One for the app: an open
 * "Two files, one detective" keeps the account's side here between its calls.
 */
@Singleton
internal class NetworkAccountRepository @Inject constructor(
    private val source: AccountsDataSource,
    private val signInFile: SignInFile,
    private val owner: SyncOwner,
    private val files: FileSettler,
    private val syncer: Syncer,
    private val sync: SyncDao,
) : AccountRepository {
    // For a sign-in left with its question open: the screen that asked is gone, and so is its scope.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val available: Boolean get() = source.available

    override val signedInAs: Flow<String?> = source.signedInAs

    override val waitingChanges: Flow<Int> = owner.waiting

    override val signInUnfinished: Flow<Boolean> = signInFile.unfinished

    override suspend fun register(account: NewAccount): AccountResult =
        source.register(account).also { files.afterRegister(it) }

    override suspend fun signIn(email: String, password: String, phone: PhoneProfile): AccountResult {
        val signedIn = source.logIn(email, password)
        return if (signedIn == AccountResult.Done) files.settle(AccountProof.Password(password), phone) else signedIn
    }

    override suspend fun keepPhoneFile(proof: AccountProof, phone: PhoneProfile): AccountResult =
        files.keepPhones(proof, phone)

    override suspend fun keepAccountFile(): AccountResult = files.keepAccounts()

    override suspend fun cancelSignIn() = files.cancel()

    override suspend fun sendWaiting(): Int {
        syncer.sync()
        return sync.observeWaitingCount().first()
    }

    override suspend fun dropUnfinishedSignIn() {
        signInFile.dropUnsettled(owner = sync.owner())
    }

    override fun leaveSignIn() {
        scope.launch { files.cancel() }
    }

    override suspend fun signOut(): AccountResult = source.logOut()

    override suspend fun deleteAccount(proof: AccountProof): AccountResult = source.deleteAccount(proof)
}
