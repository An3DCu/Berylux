package com.anadcurukovic.berylux.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.anadcurukovic.berylux.core.database.entity.AchievementUnlockEntity
import com.anadcurukovic.berylux.core.database.entity.CaseEntity
import com.anadcurukovic.berylux.core.database.entity.ChallengeEntity
import com.anadcurukovic.berylux.core.database.entity.ChangeKind
import com.anadcurukovic.berylux.core.model.CaseStatus
import com.anadcurukovic.berylux.core.model.Difficulty
import com.anadcurukovic.berylux.core.model.MY_CASES_CATEGORY_ID
import com.anadcurukovic.berylux.core.model.PullPage
import com.anadcurukovic.berylux.core.model.PulledChange
import java.time.Instant

/**
 * Writes what a pull brings, and nothing else: none of it goes in the outbox, which holds this
 * phone's own changes. A page and its cursor are applied together, or not at all.
 */
@Dao
interface PullDao {
    @Query("SELECT id FROM profiles ORDER BY id LIMIT 1")
    suspend fun profileId(): Long?

    @Query(
        "UPDATE profiles SET name = :name, sigil_seed = :sigil, pick_seed = :pick, updated_at = :at " +
            "WHERE updated_at < :at",
    )
    suspend fun applyProfile(name: String, sigil: Long, pick: Long, at: Instant): Int

    /** The account's file start, the first time a pull brings it: at register, or a phone from before it. */
    @Query("UPDATE sync_accounts SET file_started_at = :start WHERE account = :account AND file_started_at IS NULL")
    suspend fun keepFileStart(account: String, start: String)

    /** The server's last profile. Its board switch is taken unless the phone's own profile still waits to go. */
    @Query(
        "UPDATE sync_accounts SET server_profile_at = :at, on_leaderboard = CASE WHEN EXISTS " +
            "(SELECT 1 FROM outbox WHERE kind = 'PROFILE' AND parked = 0) THEN on_leaderboard ELSE :onBoard END " +
            "WHERE account = :account AND (server_profile_at IS NULL OR server_profile_at <= :at)",
    )
    suspend fun rememberServerProfile(account: String, at: Instant, onBoard: Boolean)

    @Query("SELECT * FROM cases WHERE sync_id = :syncId")
    suspend fun caseBySyncId(syncId: String): CaseEntity?

    @Insert
    suspend fun insertCase(case: CaseEntity): Long

    @Update
    suspend fun updateCase(case: CaseEntity)

    @Query("DELETE FROM cases WHERE sync_id = :syncId")
    suspend fun deleteCase(syncId: String)

    @Query("SELECT * FROM challenges WHERE sync_id = :syncId")
    suspend fun ownBySyncId(syncId: String): ChallengeEntity?

    @Query("SELECT EXISTS (SELECT 1 FROM challenges WHERE id = :id AND is_custom = 0)")
    suspend fun builtInExists(id: Long): Boolean

    @Insert
    suspend fun insertOwn(challenge: ChallengeEntity): Long

    @Query(
        "UPDATE challenges SET title = :title, description = :description, updated_at = :at " +
            "WHERE sync_id = :syncId AND deleted_at IS NULL AND updated_at < :at",
    )
    suspend fun updateOwn(syncId: String, title: String, description: String, at: Instant)

    @Query("UPDATE challenges SET deleted_at = :at WHERE id = :id AND deleted_at IS NULL")
    suspend fun markOwnDeleted(id: Long, at: Instant)

    @Query("DELETE FROM outbox WHERE kind = 'CASE' AND entity IN (SELECT sync_id FROM cases WHERE challenge_id = :id)")
    suspend fun forgetCasesOf(id: Long)

    @Query("DELETE FROM cases WHERE challenge_id = :id")
    suspend fun deleteCasesOf(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun unlock(unlock: AchievementUnlockEntity): Long

    @Query("DELETE FROM achievement_unlocks WHERE achievement_key = :key")
    suspend fun lock(key: String)

    @Query("DELETE FROM outbox WHERE kind = :kind AND entity = :entity")
    suspend fun forget(kind: ChangeKind, entity: String)

    @Query("INSERT OR IGNORE INTO sync_accounts (account) VALUES (:account)")
    suspend fun remember(account: String)

    @Query("UPDATE sync_accounts SET cursor = :cursor WHERE account = :account")
    suspend fun moveCursor(account: String, cursor: Long)

    @Query("UPDATE sync_accounts SET server_lux = :lux WHERE account = :account")
    suspend fun setServerLux(account: String, lux: Int)

    /**
     * Applies a page for [account], then moves its cursor. [luxOf] is each pulled closed case's Lux,
     * by its sync id. [now] marks own challenges the server says are gone. Returns the newer profile
     * the page brought, if it brought one: the start hour lives outside this database.
     */
    @Transaction
    suspend fun applyPage(
        account: String,
        page: PullPage,
        luxOf: Map<String, Int>,
        now: Instant,
    ): PulledChange.Profile? {
        remember(account)
        var newerProfile: PulledChange.Profile? = null
        for (change in page.changes) {
            when (change) {
                is PulledChange.Profile -> {
                    rememberServerProfile(account, change.updatedAt, change.onLeaderboard)
                    if (applyProfile(change.name, change.sigilSeed, change.pickSeed, change.updatedAt) > 0) {
                        newerProfile = change
                    }
                }
                is PulledChange.Case -> applyCase(change, luxOf[change.id] ?: 0)
                is PulledChange.OwnChallenge -> applyOwn(change)
                is PulledChange.Commendation ->
                    profileId()?.let { unlock(AchievementUnlockEntity(it, change.key, change.unlockedAt)) }
                is PulledChange.Gone -> applyGone(change, now)
            }
        }
        moveCursor(account, page.cursor)
        page.lux?.let { setServerLux(account, it) }
        page.fileStartedAt?.let { keepFileStart(account, it.toString()) }
        return newerProfile
    }

    /** A new case is stored. A known one only moves its status forward. */
    @Transaction
    suspend fun applyCase(case: PulledChange.Case, lux: Int) {
        val local = caseBySyncId(case.id)
        if (local == null) {
            val profile = profileId() ?: return
            val ownId = case.ownChallengeId
            val builtIn = case.challengeId
            val challenge = when {
                ownId != null -> ownBySyncId(ownId)?.takeIf { it.deletedAt == null }?.id
                builtIn != null && builtInExists(builtIn) -> builtIn
                else -> null
            } ?: return
            insertCase(
                CaseEntity(
                    profileId = profile,
                    challengeId = challenge,
                    status = case.status,
                    isDaily = case.isDaily,
                    acceptedAt = case.acceptedAt,
                    acceptedOn = case.acceptedOn,
                    closedAt = case.closedAt,
                    closedOn = case.closedOn,
                    luxEarned = lux,
                    syncId = case.id,
                    updatedAt = case.updatedAt,
                ),
            )
        } else if (rankOf(case.status) > rankOf(local.status)) {
            updateCase(
                local.copy(
                    status = case.status,
                    closedAt = case.closedAt,
                    closedOn = case.closedOn,
                    luxEarned = lux,
                    updatedAt = case.updatedAt,
                ),
            )
        }
    }

    /** A new own challenge is stored. A known one takes the later edit, unless it's deleted here. */
    @Transaction
    suspend fun applyOwn(own: PulledChange.OwnChallenge) {
        if (ownBySyncId(own.id) == null) {
            insertOwn(
                ChallengeEntity(
                    categoryId = MY_CASES_CATEGORY_ID,
                    title = own.title,
                    description = own.description,
                    difficulty = Difficulty.EASY,
                    isCustom = true,
                    syncId = own.id,
                    updatedAt = own.updatedAt,
                ),
            )
        } else {
            updateOwn(own.id, own.title, own.description, own.updatedAt)
        }
    }

    @Transaction
    suspend fun applyGone(gone: PulledChange.Gone, now: Instant) {
        when (gone.kind) {
            PulledChange.Kind.CASE -> {
                forget(ChangeKind.CASE, gone.id)
                deleteCase(gone.id)
            }
            PulledChange.Kind.OWN_CHALLENGE -> ownBySyncId(gone.id)?.let { own ->
                forgetCasesOf(own.id)
                deleteCasesOf(own.id)
                markOwnDeleted(own.id, now)
                forget(ChangeKind.OWN_CHALLENGE, gone.id)
            }
            PulledChange.Kind.COMMENDATION -> {
                forget(ChangeKind.COMMENDATION, gone.id)
                lock(gone.id)
            }
        }
    }
}

/** A case's status only moves forward: a close anywhere wins, and a drop beats going cold. */
private fun rankOf(status: CaseStatus): Int = FORWARD.indexOf(status)

private val FORWARD = listOf(CaseStatus.OPEN, CaseStatus.COLD, CaseStatus.DROPPED, CaseStatus.CLOSED)
