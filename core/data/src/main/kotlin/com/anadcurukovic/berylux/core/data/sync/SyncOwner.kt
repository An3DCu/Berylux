package com.anadcurukovic.berylux.core.data.sync

import com.anadcurukovic.berylux.core.database.dao.SyncDao
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.network.SyncServer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

/** Which account this phone's ids belong to, and what waits to be sent to it. */
internal class SyncOwner @Inject constructor(
    private val server: SyncServer,
    private val sync: SyncDao,
) {
    /**
     * The changes waiting for the signed-in account. None for a guest, or for an account the ids
     * don't belong to: nothing would send them.
     */
    val waiting: Flow<Int> = combine(server.accounts, sync.observeOwner(), sync.observeWaitingCount()) {
            account, owner, count ->
        if (account != null && account == owner) count else 0
    }

    /** A new account takes this phone's file: the ids now belong to it, and sync can run. */
    suspend fun afterRegister(result: AccountResult) {
        if (result == AccountResult.Done) server.account()?.let { sync.setOwner(it) }
    }
}
