package com.anadcurukovic.berylux.core.database

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.execSQL

/**
 * Version 1 to 2:
 * - Deleting a custom challenge now deletes its cases. SQLite can't change a foreign key in place.
 *   The cases table is copied into a new one with the new key, then swapped in.
 * - The "My cases" category is added for the player's own challenges.
 *
 * The SQL matches the exported schema in `schemas/.../2.json`; the migration test checks it.
 */
internal val MIGRATION_1_2 = object : Migration(1, 2) {
    private val statements = listOf(
        "CREATE TABLE IF NOT EXISTS `cases_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`profile_id` INTEGER NOT NULL, `challenge_id` INTEGER NOT NULL, `status` TEXT NOT NULL, " +
            "`is_daily` INTEGER NOT NULL, `accepted_at` INTEGER NOT NULL, `accepted_on` INTEGER NOT NULL, " +
            "`closed_at` INTEGER, `closed_on` INTEGER, `lux_earned` INTEGER NOT NULL, " +
            "FOREIGN KEY(`profile_id`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
            "FOREIGN KEY(`challenge_id`) REFERENCES `challenges`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "INSERT INTO `cases_new` SELECT `id`, `profile_id`, `challenge_id`, `status`, `is_daily`, " +
            "`accepted_at`, `accepted_on`, `closed_at`, `closed_on`, `lux_earned` FROM `cases`",
        "DROP TABLE `cases`",
        "ALTER TABLE `cases_new` RENAME TO `cases`",
        "CREATE INDEX IF NOT EXISTS `index_cases_challenge_id` ON `cases` (`challenge_id`)",
        "CREATE INDEX IF NOT EXISTS `index_cases_profile_id_accepted_on` ON `cases` (`profile_id`, `accepted_on`)",
        "CREATE INDEX IF NOT EXISTS `index_cases_profile_id_closed_on` ON `cases` (`profile_id`, `closed_on`)",
        "INSERT OR IGNORE INTO `categories` (`id`, `name`, `description`, `kind`) " +
            "VALUES (8, 'My cases', 'Challenges you wrote yourself.', 'CUSTOM')",
    )

    // Used by the app, which opens the database through SupportSQLite.
    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    // Used by the migration test, which opens it through an SQLite driver.
    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}

/**
 * Version 2 to 3: the sigil gets its own seed. Redrawing it leaves the daily picks and the rival
 * bots alone. Each profile's sigil seed starts as its pick seed. Every sigil stays as it was.
 */
internal val MIGRATION_2_3 = object : Migration(2, 3) {
    private val statements = listOf(
        "ALTER TABLE `profiles` ADD COLUMN `sigil_seed` INTEGER NOT NULL DEFAULT 0",
        "UPDATE `profiles` SET `sigil_seed` = `pick_seed`",
    )

    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}

/**
 * A random UUID, version 4, made in SQL: SQLite has no function for one. Each row that runs it gets
 * its own. Eight, four, four, four and twelve hex digits, the third group starting with 4 and the
 * fourth with 8, 9, a or b.
 */
internal const val NEW_UUID = "lower(hex(randomblob(4))) || '-' || lower(hex(randomblob(2))) || '-4' || " +
    "substr(lower(hex(randomblob(2))), 2) || '-' || substr('89ab', 1 + (abs(random()) % 4), 1) || " +
    "substr(lower(hex(randomblob(2))), 2) || '-' || lower(hex(randomblob(6)))"

/** 1 January 2000 in milliseconds: the earliest time the server takes. */
private const val EARLIEST_MILLIS = 946_684_800_000L

/**
 * Version 3 to 4: the file gets ready to sync.
 * - Cases and own challenges get a sync id, the UUID the server knows them by. Built-in challenges
 *   don't: they sync by their seed id.
 * - Cases, own challenges and the profile record when they last changed. A closed case takes its
 *   close time, any other case its accept time. Own challenges and the profile take the profile's
 *   creation: nothing older is stored for them.
 * - An own challenge can be marked deleted instead of going.
 * - The outbox lists what waits to be sent. Everything already on the phone waits: a new account
 *   takes all of it.
 * - `sync_accounts` keeps each account's cursor, and which account owns the sync ids.
 *
 * The cases table is rebuilt to add its two required columns, as in 1 to 2. The other tables only
 * gain columns.
 */
internal val MIGRATION_3_4 = object : Migration(3, 4) {
    private val statements = listOf(
        "ALTER TABLE `profiles` ADD COLUMN `updated_at` INTEGER NOT NULL DEFAULT 0",
        "UPDATE `profiles` SET `updated_at` = `created_at`",
        "ALTER TABLE `challenges` ADD COLUMN `sync_id` TEXT",
        "ALTER TABLE `challenges` ADD COLUMN `updated_at` INTEGER",
        "ALTER TABLE `challenges` ADD COLUMN `deleted_at` INTEGER",
        "UPDATE `challenges` SET `sync_id` = $NEW_UUID, " +
            "`updated_at` = coalesce((SELECT min(`created_at`) FROM `profiles`), $EARLIEST_MILLIS) " +
            "WHERE `is_custom` = 1",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_challenges_sync_id` ON `challenges` (`sync_id`)",
        "CREATE TABLE IF NOT EXISTS `cases_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`profile_id` INTEGER NOT NULL, `challenge_id` INTEGER NOT NULL, `status` TEXT NOT NULL, " +
            "`is_daily` INTEGER NOT NULL, `accepted_at` INTEGER NOT NULL, `accepted_on` INTEGER NOT NULL, " +
            "`closed_at` INTEGER, `closed_on` INTEGER, `lux_earned` INTEGER NOT NULL, " +
            "`sync_id` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, " +
            "FOREIGN KEY(`profile_id`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
            "FOREIGN KEY(`challenge_id`) REFERENCES `challenges`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "INSERT INTO `cases_new` SELECT `id`, `profile_id`, `challenge_id`, `status`, `is_daily`, " +
            "`accepted_at`, `accepted_on`, `closed_at`, `closed_on`, `lux_earned`, $NEW_UUID, " +
            "CASE WHEN `status` = 'CLOSED' AND `closed_at` IS NOT NULL THEN `closed_at` ELSE `accepted_at` END " +
            "FROM `cases`",
        "DROP TABLE `cases`",
        "ALTER TABLE `cases_new` RENAME TO `cases`",
        "CREATE INDEX IF NOT EXISTS `index_cases_challenge_id` ON `cases` (`challenge_id`)",
        "CREATE INDEX IF NOT EXISTS `index_cases_profile_id_accepted_on` ON `cases` (`profile_id`, `accepted_on`)",
        "CREATE INDEX IF NOT EXISTS `index_cases_profile_id_closed_on` ON `cases` (`profile_id`, `closed_on`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_cases_sync_id` ON `cases` (`sync_id`)",
        "CREATE TABLE IF NOT EXISTS `outbox` (`seq` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`kind` TEXT NOT NULL, `entity` TEXT NOT NULL)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_outbox_kind_entity` ON `outbox` (`kind`, `entity`)",
        "CREATE TABLE IF NOT EXISTS `sync_accounts` (`account` TEXT NOT NULL, " +
            "`cursor` INTEGER NOT NULL DEFAULT 0, `owns_ids` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`account`))",
        // Everything on the phone waits, in the order it goes up: the profile, own challenges, cases
        // and commendations.
        "INSERT INTO `outbox` (`kind`, `entity`) SELECT 'PROFILE', 'profile' WHERE EXISTS (SELECT 1 FROM `profiles`)",
        "INSERT INTO `outbox` (`kind`, `entity`) SELECT 'OWN_CHALLENGE', `sync_id` FROM `challenges` " +
            "WHERE `is_custom` = 1 ORDER BY `id`",
        "INSERT INTO `outbox` (`kind`, `entity`) SELECT 'CASE', `sync_id` FROM `cases` ORDER BY `id`",
        "INSERT OR IGNORE INTO `outbox` (`kind`, `entity`) SELECT 'COMMENDATION', `achievement_key` " +
            "FROM `achievement_unlocks` ORDER BY `unlocked_at`",
    )

    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}

/**
 * Version 4 to 5: sync runs.
 * - An outbox row can be parked: the server refused it, and it waits unsent until the thing changes.
 * - The batch in flight is kept with its key and exact body, and where each of its changes came
 *   from, until the server answers it.
 * - Each account keeps its Lux as the server counts it, the last profile the server sent (its time
 *   and the board switch), and the start hour and zone this phone last sent.
 */
internal val MIGRATION_4_5 = object : Migration(4, 5) {
    private val statements = listOf(
        "ALTER TABLE `outbox` ADD COLUMN `parked` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `sync_accounts` ADD COLUMN `server_lux` INTEGER",
        "ALTER TABLE `sync_accounts` ADD COLUMN `server_profile_at` INTEGER",
        "ALTER TABLE `sync_accounts` ADD COLUMN `on_leaderboard` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `sync_accounts` ADD COLUMN `pushed_settings` TEXT",
        "CREATE TABLE IF NOT EXISTS `sync_batch` (`key` TEXT NOT NULL, `account` TEXT NOT NULL, " +
            "`body` TEXT NOT NULL, PRIMARY KEY(`key`))",
        "CREATE TABLE IF NOT EXISTS `sync_batch_rows` (`key` TEXT NOT NULL, `idx` INTEGER NOT NULL, " +
            "`kind` TEXT NOT NULL, `entity` TEXT NOT NULL, `seq` INTEGER NOT NULL, PRIMARY KEY(`key`, `idx`))",
    )

    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}

/**
 * Version 5 to 6: each account keeps when its file started, as the server last said. A different
 * start at sign-in means another phone started the file over.
 */
internal val MIGRATION_5_6 = object : Migration(5, 6) {
    private val statement = "ALTER TABLE `sync_accounts` ADD COLUMN `file_started_at` TEXT"

    override fun migrate(db: SupportSQLiteDatabase) = db.execSQL(statement)

    override fun migrate(connection: SQLiteConnection) = connection.execSQL(statement)
}

/** Every migration, oldest first. A new version adds its migration here. */
internal val ALL_MIGRATIONS = listOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
