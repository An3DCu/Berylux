package com.anadcurukovic.berylux.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import com.anadcurukovic.berylux.core.database.NEW_UUID
import java.time.Instant

/**
 * The phone's file as a whole, for signing in to an account: whether it holds anything, giving it
 * new ids for an account that doesn't hold it, and emptying it for the account's own. Each change
 * is one transaction.
 */
@Dao
interface FileDao {
    /** A case, an own challenge not deleted, or a commendation. */
    @Query(
        "SELECT EXISTS (SELECT 1 FROM cases) " +
            "OR EXISTS (SELECT 1 FROM challenges WHERE is_custom = 1 AND deleted_at IS NULL) " +
            "OR EXISTS (SELECT 1 FROM achievement_unlocks)",
    )
    suspend fun phoneHasFile(): Boolean

    @Query("SELECT file_started_at FROM sync_accounts WHERE account = :account")
    suspend fun fileStart(account: String): String?

    @Query("SELECT owns_ids FROM sync_accounts WHERE account = :account")
    suspend fun ownsIds(account: String): Boolean?

    /** Any account owns the ids: something of this file may have gone to a server. */
    @Query("SELECT EXISTS (SELECT 1 FROM sync_accounts WHERE owns_ids = 1)")
    suspend fun idsOwned(): Boolean

    @Query("INSERT OR IGNORE INTO sync_accounts (account) VALUES (:account)")
    suspend fun remember(account: String)

    @Query("UPDATE sync_accounts SET owns_ids = (account = :account)")
    suspend fun giveIdsTo(account: String)

    @Query("DELETE FROM challenges WHERE is_custom = 1 AND deleted_at IS NOT NULL")
    suspend fun dropDeletedOwn()

    @Query("UPDATE challenges SET sync_id = $NEW_UUID WHERE is_custom = 1")
    suspend fun newOwnIds()

    @Query("UPDATE cases SET sync_id = $NEW_UUID")
    suspend fun newCaseIds()

    @Query("DELETE FROM outbox")
    suspend fun clearOutbox()

    @Query("INSERT INTO outbox (kind, entity) SELECT 'PROFILE', 'profile' WHERE EXISTS (SELECT 1 FROM profiles)")
    suspend fun markProfile()

    @Query(
        "INSERT INTO outbox (kind, entity) SELECT 'OWN_CHALLENGE', sync_id FROM challenges " +
            "WHERE is_custom = 1 ORDER BY id",
    )
    suspend fun markOwn()

    @Query("INSERT INTO outbox (kind, entity) SELECT 'CASE', sync_id FROM cases ORDER BY id")
    suspend fun markCases()

    @Query(
        "INSERT OR IGNORE INTO outbox (kind, entity) SELECT 'COMMENDATION', achievement_key " +
            "FROM achievement_unlocks ORDER BY unlocked_at",
    )
    suspend fun markCommendations()

    @Query("DELETE FROM sync_batch_rows")
    suspend fun clearBatchRows()

    @Query("DELETE FROM sync_batch")
    suspend fun clearBatch()

    @Query(
        "UPDATE sync_accounts SET cursor = :cursor, file_started_at = :fileStart, server_profile_at = :profileAt, " +
            "server_lux = NULL, pushed_settings = NULL, on_leaderboard = 0 WHERE account = :account",
    )
    suspend fun startFile(account: String, cursor: Long, fileStart: String?, profileAt: Instant?)

    @Query("DELETE FROM cases")
    suspend fun deleteCases()

    @Query("DELETE FROM challenges WHERE is_custom = 1")
    suspend fun deleteOwn()

    @Query("DELETE FROM achievement_unlocks")
    suspend fun deleteCommendations()

    /** The earliest time: any profile the server sends is newer. */
    @Query("UPDATE profiles SET lux = 0, updated_at = 0")
    suspend fun clearProfileForPull()

    @Query(
        "UPDATE sync_accounts SET cursor = 0, file_started_at = :fileStart, server_profile_at = NULL, " +
            "server_lux = NULL, pushed_settings = :settings, on_leaderboard = 0 WHERE account = :account",
    )
    suspend fun startTaking(account: String, fileStart: String, settings: String)

    /** The ids are [account]'s: none of this file has gone to another account's server. */
    @Transaction
    suspend fun own(account: String) {
        remember(account)
        giveIdsTo(account)
    }

    /**
     * The phone's file goes to [account], which doesn't hold it: every case and own challenge gets a
     * new id, deleted own challenges go, and everything waits to be sent again, in the order it goes
     * up. The batch in flight goes, and so does what the server last said. [cursor], [fileStart] and
     * [profileAt] come from the server's answer, when there was one.
     */
    @Transaction
    suspend fun sendAsNew(account: String, cursor: Long, fileStart: String?, profileAt: Instant?) {
        dropDeletedOwn()
        newOwnIds()
        newCaseIds()
        clearOutbox()
        markProfile()
        markOwn()
        markCases()
        markCommendations()
        clearBatchRows()
        clearBatch()
        remember(account)
        giveIdsTo(account)
        startFile(account, cursor, fileStart, profileAt)
    }

    /**
     * The account's file replaces the phone's: cases, own challenges, commendations and waiting
     * changes go, and the profile takes the next one the server sends. [settings] is the start hour
     * and zone line now: the first sync finds nothing to send and pulls first.
     */
    @Transaction
    suspend fun takeAccounts(account: String, fileStart: String, settings: String) {
        deleteCases()
        deleteOwn()
        deleteCommendations()
        clearOutbox()
        clearBatchRows()
        clearBatch()
        clearProfileForPull()
        remember(account)
        giveIdsTo(account)
        startTaking(account, fileStart, settings)
    }
}
