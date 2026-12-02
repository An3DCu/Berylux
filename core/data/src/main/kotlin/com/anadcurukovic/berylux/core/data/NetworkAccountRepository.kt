package com.anadcurukovic.berylux.core.data

import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.NewAccount
import com.anadcurukovic.berylux.core.network.AccountsDataSource
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** The account, through Berylux-API. The tokens stay inside core:network. */
internal class NetworkAccountRepository @Inject constructor(
    private val source: AccountsDataSource,
) : AccountRepository {
    override val available: Boolean get() = source.available

    override val signedInAs: Flow<String?> = source.signedInAs

    override suspend fun register(account: NewAccount): AccountResult = source.register(account)

    override suspend fun signIn(email: String, password: String): AccountResult = source.logIn(email, password)

    override suspend fun signOut(): AccountResult = source.logOut()

    override suspend fun deleteAccount(password: String): AccountResult = source.deleteAccount(password)
}
