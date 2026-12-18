package com.anadcurukovic.berylux.core.data.sync

import com.anadcurukovic.berylux.core.database.dao.ProfileDao
import com.anadcurukovic.berylux.core.database.dao.PullDao
import com.anadcurukovic.berylux.core.database.dao.SyncDao
import com.anadcurukovic.berylux.core.database.entity.ChangeKind
import com.anadcurukovic.berylux.core.database.entity.OutboxEntity
import com.anadcurukovic.berylux.core.domain.AccountRules
import com.anadcurukovic.berylux.core.model.OutgoingChange
import com.anadcurukovic.berylux.core.model.UserSettings
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

/**
 * Reads each waiting thing as it is now, in the app's words. A thing that's gone since it was
 * marked reads as null: its row has nothing to send.
 */
internal class OutgoingChanges @Inject constructor(
    private val profiles: ProfileDao,
    private val pull: PullDao,
    private val sync: SyncDao,
) {
    /** The order things go up in: an own challenge before the cases that name it. */
    /** The start hour and zone live in settings. A change to them since they last went marks the profile. */
    suspend fun markSettingsIfChanged(account: String, parts: ProfileParts, now: Instant) {
        if (sync.accountRow(account)?.pushedSettings == parts.settingsLine) return
        profiles.touchMarked(now)
        sync.setPushedSettings(account, parts.settingsLine)
    }

    fun order(row: OutboxEntity): Int = UPLOAD_ORDER.indexOf(row.kind)

    suspend fun changeOf(row: OutboxEntity, profile: ProfileParts): OutgoingChange? = when (row.kind) {
        ChangeKind.PROFILE -> profileOf(profile)
        ChangeKind.CASE -> caseOf(row.entity)
        ChangeKind.OWN_CHALLENGE -> ownOf(row.entity)
        ChangeKind.COMMENDATION -> sync.unlock(row.entity)?.let {
            OutgoingChange.Commendation(it.achievementKey, it.unlockedAt)
        }
    }

    /**
     * Its time is never earlier than the server's last profile: the server keeps the later edit,
     * and a phone whose clock runs behind would otherwise lose a rename.
     */
    private suspend fun profileOf(parts: ProfileParts): OutgoingChange.Profile? {
        val profile = profiles.observeFirst().first() ?: return null
        val afterServer = parts.serverProfileAt?.plusMillis(1)
        return OutgoingChange.Profile(
            name = profile.name,
            sigilSeed = profile.sigilSeed,
            timeZone = parts.zone,
            dayStartHour = parts.settings.dayStartHour,
            nextDayStartHour = parts.settings.nextDayStartHour,
            nextHourFrom = parts.settings.nextHourFrom.takeIf { parts.settings.nextDayStartHour != null },
            onLeaderboard = parts.onLeaderboard,
            updatedAt = if (afterServer != null && afterServer > profile.updatedAt) afterServer else profile.updatedAt,
        )
    }

    private suspend fun caseOf(syncId: String): OutgoingChange.Case? {
        val case = pull.caseBySyncId(syncId)
        val challenge = case?.let { sync.challenge(it.challengeId) }
        if (case == null || challenge == null) return null
        return OutgoingChange.Case(
            id = case.syncId,
            challengeId = case.challengeId.takeIf { !challenge.isCustom },
            ownChallengeId = challenge.syncId.takeIf { challenge.isCustom },
            status = case.status,
            isDaily = case.isDaily,
            acceptedAt = case.acceptedAt,
            acceptedOn = case.acceptedOn,
            closedAt = case.closedAt,
            closedOn = case.closedOn,
            updatedAt = case.updatedAt,
        )
    }

    private suspend fun ownOf(syncId: String): OutgoingChange? {
        val own = pull.ownBySyncId(syncId)
        return when {
            own == null -> null
            own.deletedAt != null -> OutgoingChange.OwnChallengeDeleted(syncId)
            else -> own.updatedAt?.let { OutgoingChange.OwnChallenge(syncId, own.title, own.description, it) }
        }
    }

    private companion object {
        val UPLOAD_ORDER =
            listOf(ChangeKind.PROFILE, ChangeKind.OWN_CHALLENGE, ChangeKind.CASE, ChangeKind.COMMENDATION)
    }
}

/** What the profile carries from outside its own row: the settings, the zone, and the server's last word. */
internal data class ProfileParts(
    val settings: UserSettings,
    val zone: String,
    val onLeaderboard: Boolean,
    val serverProfileAt: Instant?,
) {
    /** The start hour and zone as one line: a change to it marks the profile. */
    val settingsLine: String
        get() = listOf(zone, settings.dayStartHour, settings.nextDayStartHour, settings.nextHourFrom).joinToString("|")

    companion object {
        fun zoneOf(zone: ZoneId): String = AccountRules.zoneIdFor(zone)
    }
}
