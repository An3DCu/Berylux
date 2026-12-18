package com.anadcurukovic.berylux.core.data.sync

import com.anadcurukovic.berylux.core.database.asModel
import com.anadcurukovic.berylux.core.database.dao.ChallengeDao
import com.anadcurukovic.berylux.core.database.dao.ProfileDao
import com.anadcurukovic.berylux.core.database.dao.PullDao
import com.anadcurukovic.berylux.core.database.dao.SyncDao
import com.anadcurukovic.berylux.core.domain.LuxRules
import com.anadcurukovic.berylux.core.model.CaseStatus
import com.anadcurukovic.berylux.core.model.PullPage
import com.anadcurukovic.berylux.core.model.PulledChange
import kotlinx.coroutines.flow.first
import java.time.Instant
import javax.inject.Inject

/**
 * Writes a pulled page into this phone's file, with the Lux each closed case earned by the app's
 * rules. Takes the server's Lux count as this phone's own once nothing waits.
 */
internal class PageApplier @Inject constructor(
    private val pull: PullDao,
    private val challenges: ChallengeDao,
    private val sync: SyncDao,
    private val profiles: ProfileDao,
) {
    /** Returns the newer profile the page brought, if it brought one. */
    suspend fun apply(account: String, page: PullPage, now: Instant): PulledChange.Profile? =
        pull.applyPage(account, page, luxOf(page), now)

    /** Once nothing waits, the server's count is this phone's own too: it shows after a sign-out. */
    suspend fun takeServerLuxIfNothingWaits(account: String) {
        val lux = sync.accountRow(account)?.serverLux ?: return
        if (sync.observeWaitingCount().first() == 0) profiles.setLux(lux)
    }

    /** A case on an own challenge earns nothing. */
    private suspend fun luxOf(page: PullPage): Map<String, Int> = page.changes
        .filterIsInstance<PulledChange.Case>()
        .filter { it.status == CaseStatus.CLOSED }
        .associate { case ->
            val challenge = case.challengeId?.let { challenges.get(it) }?.asModel()
            case.id to (challenge?.let { LuxRules.forCase(it, case.isDaily) } ?: 0)
        }
}
