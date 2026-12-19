package com.anadcurukovic.berylux.core.data

import com.anadcurukovic.berylux.core.data.sync.Syncer
import com.anadcurukovic.berylux.core.database.dao.ProfileDao
import com.anadcurukovic.berylux.core.database.dao.SyncDao
import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import com.anadcurukovic.berylux.core.domain.repository.BoardRepository
import com.anadcurukovic.berylux.core.domain.repository.TimeSource
import com.anadcurukovic.berylux.core.model.BoardAnswer
import com.anadcurukovic.berylux.core.network.BoardServer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject

/**
 * The online board, through Berylux-API. Only the account this phone's ids belong to has one: a
 * guest, a sign-in not yet settled and a build without a server have only the bots.
 */
internal class NetworkBoardRepository @Inject constructor(
    private val server: BoardServer,
    private val accounts: AccountRepository,
    private val syncDao: SyncDao,
    private val profiles: ProfileDao,
    private val syncer: Syncer,
    private val time: TimeSource,
) : BoardRepository {
    @OptIn(ExperimentalCoroutinesApi::class)
    override val onBoard: Flow<Boolean?> = syncer.syncingAccount.flatMapLatest { account ->
        if (account == null || !accounts.available) flowOf(null) else syncDao.observeOnBoard(account)
    }

    override suspend fun board(): BoardAnswer = server.board()

    override suspend fun setOnBoard(on: Boolean) {
        val account = syncer.syncingAccount.first() ?: return
        profiles.setOnBoardMarked(account, on, time.now())
        syncer.sync()
    }

    override suspend fun sendWaiting() {
        if (syncDao.observeWaitingCount().first() > 0) syncer.sync()
    }
}
