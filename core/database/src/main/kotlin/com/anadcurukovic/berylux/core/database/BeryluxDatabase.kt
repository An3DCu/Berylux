package com.anadcurukovic.berylux.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.anadcurukovic.berylux.core.database.dao.AchievementDao
import com.anadcurukovic.berylux.core.database.dao.CaseDao
import com.anadcurukovic.berylux.core.database.dao.CategoryDao
import com.anadcurukovic.berylux.core.database.dao.ChallengeDao
import com.anadcurukovic.berylux.core.database.dao.FileDao
import com.anadcurukovic.berylux.core.database.dao.ProfileDao
import com.anadcurukovic.berylux.core.database.dao.PullDao
import com.anadcurukovic.berylux.core.database.dao.SyncDao
import com.anadcurukovic.berylux.core.database.entity.AchievementUnlockEntity
import com.anadcurukovic.berylux.core.database.entity.CaseEntity
import com.anadcurukovic.berylux.core.database.entity.CategoryEntity
import com.anadcurukovic.berylux.core.database.entity.ChallengeEntity
import com.anadcurukovic.berylux.core.database.entity.OutboxEntity
import com.anadcurukovic.berylux.core.database.entity.ProfileEntity
import com.anadcurukovic.berylux.core.database.entity.SyncAccountEntity
import com.anadcurukovic.berylux.core.database.entity.SyncBatchEntity
import com.anadcurukovic.berylux.core.database.entity.SyncBatchRowEntity

@Database(
    entities = [
        ProfileEntity::class,
        CategoryEntity::class,
        ChallengeEntity::class,
        CaseEntity::class,
        AchievementUnlockEntity::class,
        OutboxEntity::class,
        SyncAccountEntity::class,
        SyncBatchEntity::class,
        SyncBatchRowEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
@TypeConverters(TimeConverters::class)
abstract class BeryluxDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun categoryDao(): CategoryDao
    abstract fun challengeDao(): ChallengeDao
    abstract fun caseDao(): CaseDao
    abstract fun achievementDao(): AchievementDao
    abstract fun syncDao(): SyncDao
    abstract fun pullDao(): PullDao
    abstract fun fileDao(): FileDao

    companion object {
        const val NAME = "berylux.db"
    }
}
