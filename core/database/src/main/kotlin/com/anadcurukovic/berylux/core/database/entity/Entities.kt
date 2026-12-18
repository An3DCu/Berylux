package com.anadcurukovic.berylux.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.anadcurukovic.berylux.core.model.CaseStatus
import com.anadcurukovic.berylux.core.model.CategoryKind
import com.anadcurukovic.berylux.core.model.Difficulty
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** [updatedAt] moves when the name or the sigil changes, not the Lux: the server counts that. */
@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val lux: Int = 0,
    @ColumnInfo(name = "pick_seed") val pickSeed: Long,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
    @ColumnInfo(name = "sigil_seed", defaultValue = "0") val sigilSeed: Long = pickSeed,
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Instant = createdAt,
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val description: String,
    val kind: CategoryKind,
)

/**
 * Seed challenges keep the ids from the seed file. Custom ones get new ids above them, and a
 * [syncId] the server knows them by. A deleted custom one stays, with [deletedAt]: that's how the
 * delete reaches the server. Built-in ones have neither: they sync by their seed id.
 */
@Entity(
    tableName = "challenges",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("category_id"), Index(value = ["sync_id"], unique = true)],
)
data class ChallengeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "category_id") val categoryId: Long,
    val title: String,
    val description: String,
    val difficulty: Difficulty,
    @ColumnInfo(name = "is_custom") val isCustom: Boolean = false,
    @ColumnInfo(name = "sync_id") val syncId: String? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant? = null,
    @ColumnInfo(name = "deleted_at") val deletedAt: Instant? = null,
)

/**
 * Deleting a custom challenge deletes its cases too: by the foreign key until version 4, and by the
 * delete itself since, as the challenge is only marked. [syncId] is the id the server knows.
 */
@Entity(
    tableName = "cases",
    foreignKeys = [
        ForeignKey(
            entity = ProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profile_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ChallengeEntity::class,
            parentColumns = ["id"],
            childColumns = ["challenge_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("challenge_id"),
        Index(value = ["profile_id", "accepted_on"]),
        Index(value = ["profile_id", "closed_on"]),
        Index(value = ["sync_id"], unique = true),
    ],
)
data class CaseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "challenge_id") val challengeId: Long,
    val status: CaseStatus,
    @ColumnInfo(name = "is_daily") val isDaily: Boolean,
    @ColumnInfo(name = "accepted_at") val acceptedAt: Instant,
    @ColumnInfo(name = "accepted_on") val acceptedOn: LocalDate,
    @ColumnInfo(name = "closed_at") val closedAt: Instant? = null,
    @ColumnInfo(name = "closed_on") val closedOn: LocalDate? = null,
    @ColumnInfo(name = "lux_earned") val luxEarned: Int = 0,
    @ColumnInfo(name = "sync_id") val syncId: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "updated_at") val updatedAt: Instant = acceptedAt,
)

/**
 * Which achievements a profile has unlocked. The achievements themselves are rules in code
 * (core loop round). Only the key and the moment are stored.
 */
@Entity(
    tableName = "achievement_unlocks",
    primaryKeys = ["profile_id", "achievement_key"],
    foreignKeys = [
        ForeignKey(
            entity = ProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profile_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class AchievementUnlockEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "achievement_key") val achievementKey: String,
    @ColumnInfo(name = "unlocked_at") val unlockedAt: Instant,
)

/** What changed and waits to be sent: the profile, a case, an own challenge or a commendation. */
enum class ChangeKind { PROFILE, CASE, OWN_CHALLENGE, COMMENDATION }

/**
 * One thing waiting to be sent. [entity] names it: a case's or own challenge's sync id, a
 * commendation's key, or [PROFILE] for the profile. A later change to the same thing replaces the
 * row, and with it [seq]. The state that goes up is read when it's sent. [parked] marks one the
 * server refused: it waits, unsent, until the thing changes again.
 */
@Entity(tableName = "outbox", indices = [Index(value = ["kind", "entity"], unique = true)])
data class OutboxEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val kind: ChangeKind,
    val entity: String,
    @ColumnInfo(defaultValue = "0") val parked: Boolean = false,
) {
    companion object {
        const val PROFILE = "profile"
    }
}

/**
 * An account this phone has synced with. [cursor] is where its next pull starts. [ownsIds] marks
 * the one account the phone's sync ids belong to: under any other, they'd be refused.
 * [serverLux] is the account's Lux as the server last counted it. [serverProfileAt] and
 * [onLeaderboard] are from the last profile the server sent. [pushedSettings] is the start hour
 * and zone this phone last sent: a change to them marks the profile. [fileStartedAt] is when the
 * account's file started, as the server said it, kept as its text.
 */
@Entity(tableName = "sync_accounts")
data class SyncAccountEntity(
    @PrimaryKey val account: String,
    @ColumnInfo(defaultValue = "0") val cursor: Long = 0,
    @ColumnInfo(name = "owns_ids", defaultValue = "0") val ownsIds: Boolean = false,
    @ColumnInfo(name = "server_lux") val serverLux: Int? = null,
    @ColumnInfo(name = "server_profile_at") val serverProfileAt: Instant? = null,
    @ColumnInfo(name = "on_leaderboard", defaultValue = "0") val onLeaderboard: Boolean = false,
    @ColumnInfo(name = "pushed_settings") val pushedSettings: String? = null,
    @ColumnInfo(name = "file_started_at") val fileStartedAt: String? = null,
)

/**
 * The batch sent and not yet answered: its key and exact body, for [account] only. Sent again as
 * it is until the server answers, after a lost connection or the app being closed.
 */
@Entity(tableName = "sync_batch")
data class SyncBatchEntity(
    @PrimaryKey val key: String,
    val account: String,
    val body: String,
)

/** Which outbox row each change of the batch came from, and its [seq] when it was sent. */
@Entity(tableName = "sync_batch_rows", primaryKeys = ["key", "idx"])
data class SyncBatchRowEntity(
    val key: String,
    val idx: Int,
    val kind: ChangeKind,
    val entity: String,
    val seq: Long,
)

/** A case with the challenge it's about, for lists like the tracker. */
data class CaseWithChallenge(
    @Embedded val case: CaseEntity,
    @Relation(parentColumn = "challenge_id", entityColumn = "id")
    val challenge: ChallengeEntity,
)
