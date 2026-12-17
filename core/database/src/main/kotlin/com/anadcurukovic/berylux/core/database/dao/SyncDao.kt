package com.anadcurukovic.berylux.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import com.anadcurukovic.berylux.core.database.entity.OutboxEntity
import kotlinx.coroutines.flow.Flow

/** What waits to be sent, and what the phone knows of the accounts it has synced with. */
@Dao
interface SyncDao {
    /** Everything waiting, oldest change first. */
    @Query("SELECT * FROM outbox ORDER BY seq")
    suspend fun waiting(): List<OutboxEntity>

    @Query("SELECT count(*) FROM outbox")
    fun observeWaitingCount(): Flow<Int>

    /** The account the phone's sync ids belong to, if any. */
    @Query("SELECT account FROM sync_accounts WHERE owns_ids = 1")
    suspend fun owner(): String?

    /** Where the account's next pull starts. Null for an account never synced here. */
    @Query("SELECT cursor FROM sync_accounts WHERE account = :account")
    suspend fun cursor(account: String): Long?

    @Query("INSERT OR IGNORE INTO sync_accounts (account) VALUES (:account)")
    suspend fun remember(account: String)

    @Query("UPDATE sync_accounts SET owns_ids = (account = :account)")
    suspend fun giveIdsTo(account: String)

    @Query("UPDATE sync_accounts SET cursor = :cursor WHERE account = :account")
    suspend fun moveCursor(account: String, cursor: Long)

    /** The phone's sync ids now belong to [account], and to no other. */
    @Transaction
    suspend fun setOwner(account: String) {
        remember(account)
        giveIdsTo(account)
    }

    @Transaction
    suspend fun setCursor(account: String, cursor: Long) {
        remember(account)
        moveCursor(account, cursor)
    }
}
