package com.anadcurukovic.berylux.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.anadcurukovic.berylux.core.database.entity.AchievementUnlockEntity
import com.anadcurukovic.berylux.core.database.entity.ChallengeEntity
import com.anadcurukovic.berylux.core.database.entity.ChangeKind
import com.anadcurukovic.berylux.core.database.entity.OutboxEntity
import com.anadcurukovic.berylux.core.database.entity.SyncAccountEntity
import com.anadcurukovic.berylux.core.database.entity.SyncBatchEntity
import com.anadcurukovic.berylux.core.database.entity.SyncBatchRowEntity
import kotlinx.coroutines.flow.Flow

/** What became of one sent change: the row goes, is parked, or waits to be sent again. */
enum class Settlement { SENT, PARKED, HELD }

/** What waits to be sent, the batch in flight, and what the phone knows of each account. */
@Dao
interface SyncDao {
    /** Everything waiting, parked or not, oldest change first. */
    @Query("SELECT * FROM outbox ORDER BY seq")
    suspend fun waiting(): List<OutboxEntity>

    /** What can go in the next batch: everything waiting but the parked. */
    @Query("SELECT * FROM outbox WHERE parked = 0 ORDER BY seq")
    suspend fun toSend(): List<OutboxEntity>

    /** How many changes wait to be sent. Parked ones don't count: they won't be sent. */
    @Query("SELECT count(*) FROM outbox WHERE parked = 0")
    fun observeWaitingCount(): Flow<Int>

    /** The newest change's number. A new number means something changed. */
    @Query("SELECT max(seq) FROM outbox")
    fun observeLatestSeq(): Flow<Long?>

    /** The account the phone's sync ids belong to, if any. */
    @Query("SELECT account FROM sync_accounts WHERE owns_ids = 1")
    suspend fun owner(): String?

    @Query("SELECT account FROM sync_accounts WHERE owns_ids = 1")
    fun observeOwner(): Flow<String?>

    /** Where the account's next pull starts. Null for an account never synced here. */
    @Query("SELECT cursor FROM sync_accounts WHERE account = :account")
    suspend fun cursor(account: String): Long?

    @Query("SELECT * FROM sync_accounts WHERE account = :account")
    suspend fun accountRow(account: String): SyncAccountEntity?

    /** Whether [account] is on the board, as the phone has it: the server's last word, or a switch not yet sent. */
    @Query("SELECT on_leaderboard FROM sync_accounts WHERE account = :account")
    fun observeOnBoard(account: String): Flow<Boolean?>

    /** A challenge by its local id, deleted or not. */
    @Query("SELECT * FROM challenges WHERE id = :id")
    suspend fun challenge(id: Long): ChallengeEntity?

    @Query("SELECT * FROM achievement_unlocks WHERE achievement_key = :key ORDER BY unlocked_at LIMIT 1")
    suspend fun unlock(key: String): AchievementUnlockEntity?

    /** The account's Lux as the server last counted it, while it owns the phone's ids. */
    @Query("SELECT server_lux FROM sync_accounts WHERE account = :account AND owns_ids = 1")
    fun observeServerLux(account: String): Flow<Int?>

    @Query("INSERT OR IGNORE INTO sync_accounts (account) VALUES (:account)")
    suspend fun remember(account: String)

    @Query("UPDATE sync_accounts SET owns_ids = (account = :account)")
    suspend fun giveIdsTo(account: String)

    @Query("UPDATE sync_accounts SET cursor = :cursor WHERE account = :account")
    suspend fun moveCursor(account: String, cursor: Long)

    @Query("UPDATE sync_accounts SET server_lux = :lux WHERE account = :account")
    suspend fun setServerLux(account: String, lux: Int)

    @Query("UPDATE sync_accounts SET pushed_settings = :settings WHERE account = :account")
    suspend fun setPushedSettings(account: String, settings: String)

    @Query("UPDATE outbox SET parked = 1 WHERE kind = :kind AND entity = :entity AND seq = :seq")
    suspend fun park(kind: ChangeKind, entity: String, seq: Long)

    /** Removes a sent row, unless the thing changed again while it was in flight: that row has a new seq. */
    @Query("DELETE FROM outbox WHERE kind = :kind AND entity = :entity AND seq = :seq")
    suspend fun sent(kind: ChangeKind, entity: String, seq: Long)

    /** Removes a row whatever its seq: the thing it names is gone. */
    @Query("DELETE FROM outbox WHERE kind = :kind AND entity = :entity")
    suspend fun forget(kind: ChangeKind, entity: String)

    @Query("SELECT * FROM sync_batch LIMIT 1")
    suspend fun frozen(): SyncBatchEntity?

    @Query("SELECT * FROM sync_batch_rows WHERE `key` = :key ORDER BY idx")
    suspend fun frozenRows(key: String): List<SyncBatchRowEntity>

    @Insert
    suspend fun insertBatch(batch: SyncBatchEntity)

    @Insert
    suspend fun insertBatchRows(rows: List<SyncBatchRowEntity>)

    @Query("DELETE FROM sync_batch_rows")
    suspend fun clearBatchRows()

    @Query("DELETE FROM sync_batch")
    suspend fun clearBatch()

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

    /** Keeps a batch, with where each change came from, until the server answers it. One at a time. */
    @Transaction
    suspend fun freeze(batch: SyncBatchEntity, rows: List<SyncBatchRowEntity>) {
        dropBatch()
        insertBatch(batch)
        insertBatchRows(rows)
    }

    @Transaction
    suspend fun dropBatch() {
        clearBatchRows()
        clearBatch()
    }

    /** Applies the server's answer to each change of the batch, then lets the batch go. */
    @Transaction
    suspend fun settle(rows: List<SyncBatchRowEntity>, settlements: List<Settlement>) {
        rows.zip(settlements).forEach { (row, settlement) ->
            when (settlement) {
                Settlement.SENT -> sent(row.kind, row.entity, row.seq)
                Settlement.PARKED -> park(row.kind, row.entity, row.seq)
                Settlement.HELD -> Unit
            }
        }
        dropBatch()
    }
}
