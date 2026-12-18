package com.anadcurukovic.berylux.core.data

import com.anadcurukovic.berylux.core.data.sync.SyncOwner
import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.NewAccount
import com.anadcurukovic.berylux.core.network.AccountsDataSource
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** The account, through Berylux-API. The tokens stay inside core:network. */
internal class NetworkAccountRepository @Inject constructor(
    private val source: AccountsDataSource,
    private val owner: SyncOwner,
) : AccountRepository {
    override val available: Boolean get() = source.available

    override val signedInAs: Flow<String?> = source.signedInAs

    override val waitingChanges: Flow<Int> = owner.waiting

    override suspend fun register(account: NewAccount): AccountResult =
        source.register(account).also { owner.afterRegister(it) }

    /** The ids stay with the account they belong to: signing in to an account that has a file comes later. */
    override suspend fun signIn(email: String, password: String): AccountResult = source.logIn(email, password)

    override suspend fun signOut(): AccountResult = source.logOut()

    override suspend fun deleteAccount(password: String): AccountResult = source.deleteAccount(password)
}
