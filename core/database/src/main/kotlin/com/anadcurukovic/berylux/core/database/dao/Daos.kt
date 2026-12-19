package com.anadcurukovic.berylux.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.anadcurukovic.berylux.core.database.entity.AchievementUnlockEntity
import com.anadcurukovic.berylux.core.database.entity.CaseEntity
import com.anadcurukovic.berylux.core.database.entity.CaseWithChallenge
import com.anadcurukovic.berylux.core.database.entity.CategoryEntity
import com.anadcurukovic.berylux.core.database.entity.ChallengeEntity
import com.anadcurukovic.berylux.core.database.entity.ChangeKind
import com.anadcurukovic.berylux.core.database.entity.OutboxEntity
import com.anadcurukovic.berylux.core.database.entity.ProfileEntity
import com.anadcurukovic.berylux.core.model.CaseStatus
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate

/**
 * Marks a thing as changed and waiting to be sent. A row already waiting for it is replaced, which
 * gives it a new, higher `seq`. Every change to a synced thing calls this in its own transaction.
 */
private const val MARK_CHANGED = "INSERT OR REPLACE INTO outbox (kind, entity) VALUES (:kind, :entity)"

@Dao
interface ProfileDao {
    /** The guest profile, or null before the first launch has made one. */
    @Query("SELECT * FROM profiles ORDER BY id LIMIT 1")
    fun observeFirst(): Flow<ProfileEntity?>

    @Insert
    suspend fun insert(profile: ProfileEntity): Long

    @Query("UPDATE profiles SET name = :name, updated_at = :at WHERE id = :id")
    suspend fun rename(id: Long, name: String, at: Instant): Int

    /** Lux isn't part of the profile that syncs: the server counts it. Nothing is marked. */
    @Query("UPDATE profiles SET lux = lux + :amount WHERE id = :id")
    suspend fun addLux(id: Long, amount: Int)

    @Query("UPDATE profiles SET sigil_seed = :seed, updated_at = :at WHERE id = :id")
    suspend fun setSigilSeed(id: Long, seed: Long, at: Instant): Int

    /** The server's count, taken as this phone's own once nothing waits to be sent. Nothing is marked. */
    @Query("UPDATE profiles SET lux = :lux")
    suspend fun setLux(lux: Int)

    /** Moves the profile's time forward, never back: a change kept outside this database. */
    @Query("UPDATE profiles SET updated_at = max(updated_at, :at)")
    suspend fun touch(at: Instant): Int

    @Query(MARK_CHANGED)
    suspend fun markChanged(kind: ChangeKind, entity: String)

    @Transaction
    suspend fun insertMarked(profile: ProfileEntity): Long =
        insert(profile).also { markChanged(ChangeKind.PROFILE, OutboxEntity.PROFILE) }

    @Transaction
    suspend fun renameMarked(id: Long, name: String, at: Instant) {
        if (rename(id, name, at) > 0) markChanged(ChangeKind.PROFILE, OutboxEntity.PROFILE)
    }

    @Transaction
    suspend fun setSigilSeedMarked(id: Long, seed: Long, at: Instant) {
        if (setSigilSeed(id, seed, at) > 0) markChanged(ChangeKind.PROFILE, OutboxEntity.PROFILE)
    }

    /** The start hour or the zone changed: they live in settings, and the profile carries them. */
    @Transaction
    suspend fun touchMarked(at: Instant) {
        if (touch(at) > 0) markChanged(ChangeKind.PROFILE, OutboxEntity.PROFILE)
    }

    @Query("UPDATE sync_accounts SET on_leaderboard = :on WHERE account = :account")
    suspend fun setOnBoard(account: String, on: Boolean): Int

    /** The board switch lives beside the account and goes up with the profile. The profile is touched and marked. */
    @Transaction
    suspend fun setOnBoardMarked(account: String, on: Boolean, at: Instant) {
        if (setOnBoard(account, on) > 0) touchMarked(at)
    }
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY id")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE id = :id")
    fun observe(id: Long): Flow<CategoryEntity?>
}

/** A custom challenge marked deleted is gone to every reader here. */
@Dao
interface ChallengeDao {
    @Query("SELECT * FROM challenges WHERE deleted_at IS NULL ORDER BY id")
    fun observeAll(): Flow<List<ChallengeEntity>>

    @Query("SELECT * FROM challenges WHERE category_id = :categoryId AND deleted_at IS NULL ORDER BY id")
    fun observeInCategory(categoryId: Long): Flow<List<ChallengeEntity>>

    @Query("SELECT * FROM challenges WHERE is_custom = 1 AND deleted_at IS NULL ORDER BY id")
    fun observeCustom(): Flow<List<ChallengeEntity>>

    @Query("SELECT * FROM challenges WHERE id = :id AND deleted_at IS NULL")
    suspend fun get(id: Long): ChallengeEntity?

    @Insert
    suspend fun insert(challenge: ChallengeEntity): Long

    /** Only custom challenges not deleted can be changed. Returns how many rows changed. */
    @Query(
        "UPDATE challenges SET title = :title, description = :description, updated_at = :at " +
            "WHERE id = :id AND is_custom = 1 AND deleted_at IS NULL",
    )
    suspend fun updateCustom(id: Long, title: String, description: String, at: Instant): Int

    @Query("SELECT sync_id FROM challenges WHERE id = :id AND is_custom = 1 AND deleted_at IS NULL")
    suspend fun liveCustomSyncId(id: Long): String?

    @Query("UPDATE challenges SET deleted_at = :at, updated_at = :at WHERE id = :id")
    suspend fun markDeleted(id: Long, at: Instant)

    /** Its cases' waiting rows go: the server deletes those cases itself, with the challenge. */
    @Query("DELETE FROM outbox WHERE kind = 'CASE' AND entity IN (SELECT sync_id FROM cases WHERE challenge_id = :id)")
    suspend fun forgetCasesOf(id: Long)

    @Query("DELETE FROM cases WHERE challenge_id = :id")
    suspend fun deleteCasesOf(id: Long)

    @Query(MARK_CHANGED)
    suspend fun markChanged(kind: ChangeKind, entity: String)

    /** A new custom challenge, with its sync id set. */
    @Transaction
    suspend fun insertCustom(challenge: ChallengeEntity): Long =
        insert(challenge).also { markChanged(ChangeKind.OWN_CHALLENGE, checkNotNull(challenge.syncId)) }

    @Transaction
    suspend fun updateCustomMarked(id: Long, title: String, description: String, at: Instant): Int {
        val syncId = liveCustomSyncId(id) ?: return 0
        return updateCustom(id, title, description, at).also { markChanged(ChangeKind.OWN_CHALLENGE, syncId) }
    }

    /**
     * Marks a custom challenge deleted and deletes its cases. Returns how many challenges went: 0
     * for a built-in one, one already deleted, or none.
     */
    @Transaction
    suspend fun deleteCustom(id: Long, at: Instant): Int {
        val syncId = liveCustomSyncId(id) ?: return 0
        forgetCasesOf(id)
        deleteCasesOf(id)
        markDeleted(id, at)
        markChanged(ChangeKind.OWN_CHALLENGE, syncId)
        return 1
    }
}

@Dao
interface CaseDao {
    @Transaction
    @Query("SELECT * FROM cases WHERE profile_id = :profileId ORDER BY accepted_at DESC")
    fun observeAll(profileId: Long): Flow<List<CaseWithChallenge>>

    @Transaction
    @Query("SELECT * FROM cases WHERE profile_id = :profileId AND accepted_on = :day ORDER BY accepted_at")
    fun observeAcceptedOn(profileId: Long, day: LocalDate): Flow<List<CaseWithChallenge>>

    /** The game days with at least one closed case: what streaks are counted from. */
    @Query(
        "SELECT DISTINCT closed_on FROM cases " +
            "WHERE profile_id = :profileId AND status = 'CLOSED' AND closed_on IS NOT NULL ORDER BY closed_on",
    )
    fun observeClosedDays(profileId: Long): Flow<List<LocalDate>>

    @Insert
    suspend fun insert(case: CaseEntity): Long

    @Query("SELECT sync_id FROM cases WHERE id = :id")
    suspend fun syncIdOf(id: Long): String?

    @Query(
        "UPDATE cases SET status = 'CLOSED', closed_at = :at, closed_on = :on, lux_earned = :lux, updated_at = :at " +
            "WHERE id = :id AND status = 'OPEN'",
    )
    suspend fun close(id: Long, at: Instant, on: LocalDate, lux: Int): Int

    @Query("UPDATE cases SET status = :status, updated_at = :at WHERE id = :id AND status = 'OPEN'")
    suspend fun setStatusIfOpen(id: Long, status: CaseStatus, at: Instant): Int

    @Query(
        "INSERT OR REPLACE INTO outbox (kind, entity) SELECT 'CASE', sync_id FROM cases " +
            "WHERE profile_id = :profileId AND status = 'OPEN' AND accepted_on < :day",
    )
    suspend fun markGoingCold(profileId: Long, day: LocalDate)

    @Query(
        "UPDATE cases SET status = 'COLD', updated_at = :at " +
            "WHERE profile_id = :profileId AND status = 'OPEN' AND accepted_on < :day",
    )
    suspend fun setColdBefore(profileId: Long, day: LocalDate, at: Instant): Int

    /** Adds [amount] to the Lux of the case's profile. A negative amount takes Lux, never below 0. */
    @Query(
        "UPDATE profiles SET lux = MAX(lux + :amount, 0) " +
            "WHERE id = (SELECT profile_id FROM cases WHERE id = :caseId)",
    )
    suspend fun changeOwnerLux(caseId: Long, amount: Int)

    @Query(MARK_CHANGED)
    suspend fun markChanged(kind: ChangeKind, entity: String)

    @Transaction
    suspend fun insertMarked(case: CaseEntity): Long =
        insert(case).also { markChanged(ChangeKind.CASE, case.syncId) }

    /** Cases still open from a day before [day] go cold, each marked. Returns how many did. */
    @Transaction
    suspend fun markColdBefore(profileId: Long, day: LocalDate, at: Instant): Int {
        markGoingCold(profileId, day)
        return setColdBefore(profileId, day, at)
    }

    /** Closes an open case and pays its Lux in one transaction. False when it wasn't open. */
    @Transaction
    suspend fun closeAndPay(id: Long, at: Instant, on: LocalDate, lux: Int): Boolean {
        if (close(id, at, on, lux) == 0) return false
        changeOwnerLux(id, lux)
        markChanged(ChangeKind.CASE, checkNotNull(syncIdOf(id)))
        return true
    }

    /** Drops an open case at [at] and takes the penalty in one transaction. False when it wasn't open. */
    @Transaction
    suspend fun dropAndCharge(id: Long, penalty: Int, at: Instant): Boolean {
        if (setStatusIfOpen(id, CaseStatus.DROPPED, at) == 0) return false
        changeOwnerLux(id, -penalty)
        markChanged(ChangeKind.CASE, checkNotNull(syncIdOf(id)))
        return true
    }
}

@Dao
interface AchievementDao {
    @Query("SELECT * FROM achievement_unlocks WHERE profile_id = :profileId ORDER BY unlocked_at")
    fun observeUnlocked(profileId: Long): Flow<List<AchievementUnlockEntity>>

    /** Unlocking twice keeps the first time. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun unlock(unlock: AchievementUnlockEntity): Long

    @Query(MARK_CHANGED)
    suspend fun markChanged(kind: ChangeKind, entity: String)

    /** An unlock, marked only when it's new. Returns -1 for one already there. */
    @Transaction
    suspend fun unlockMarked(unlock: AchievementUnlockEntity): Long =
        unlock(unlock).also { if (it != -1L) markChanged(ChangeKind.COMMENDATION, unlock.achievementKey) }
}
