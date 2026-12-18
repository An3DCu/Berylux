package com.anadcurukovic.berylux.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Each test opens an old exported schema, fills it, migrates and checks the data survived.
 * `runMigrationsAndValidate` also makes Room compare the result with the new exported schema.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation = InstrumentationRegistry.getInstrumentation(),
        file = context().getDatabasePath("migration-test.db"),
        driver = AndroidSQLiteDriver(),
        databaseClass = BeryluxDatabase::class,
    )

    private fun SQLiteConnection.longs(sql: String): List<Long> {
        val statement = prepare(sql)
        val values = mutableListOf<Long>()
        while (statement.step()) values += statement.getLong(0)
        statement.close()
        return values
    }

    private fun SQLiteConnection.text(sql: String): String {
        val statement = prepare(sql)
        statement.step()
        return statement.getText(0).also { statement.close() }
    }

    @Test
    fun `version 1 can be created from its exported schema`() {
        val connection = helper.createDatabase(1)
        assertThat(connection.longs("SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name = 'cases'"))
            .containsExactly(1L)
        connection.close()
    }

    @Test
    fun `1 to 2 keeps every case and adds My cases`() {
        helper.createDatabase(1).apply {
            execSQL("INSERT INTO profiles (id, name, lux, pick_seed, created_at) VALUES (1, 'Guest', 63, 42, 0)")
            execSQL("INSERT INTO categories (id, name, description, kind) VALUES (1, 'Body', '', 'REGULAR')")
            execSQL(
                "INSERT INTO challenges (id, category_id, title, description, difficulty, is_custom) " +
                    "VALUES (1, 1, 'Stretch break', '', 'EASY', 0), (57, 1, 'My own', '', 'EASY', 1)",
            )
            execSQL(
                "INSERT INTO cases (id, profile_id, challenge_id, status, is_daily, accepted_at, accepted_on, " +
                    "closed_at, closed_on, lux_earned) VALUES " +
                    "(1, 1, 1, 'CLOSED', 1, 1000, 20398, 2000, 20398, 15), " +
                    "(2, 1, 57, 'OPEN', 0, 3000, 20399, NULL, NULL, 0)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(2, ALL_MIGRATIONS)

        assertThat(migrated.longs("SELECT id FROM cases ORDER BY id")).containsExactly(1L, 2L).inOrder()
        assertThat(migrated.longs("SELECT lux_earned FROM cases WHERE id = 1")).containsExactly(15L)
        assertThat(migrated.longs("SELECT closed_on FROM cases WHERE id = 1")).containsExactly(20398L)
        assertThat(migrated.text("SELECT kind FROM categories WHERE id = 8")).isEqualTo("CUSTOM")
        assertThat(migrated.longs("SELECT lux FROM profiles WHERE id = 1")).containsExactly(63L)
        migrated.close()
    }

    @Test
    fun `after 1 to 2, deleting a challenge deletes its cases`() {
        helper.createDatabase(1).apply {
            execSQL("INSERT INTO profiles (id, name, lux, pick_seed, created_at) VALUES (1, 'Guest', 0, 42, 0)")
            execSQL("INSERT INTO categories (id, name, description, kind) VALUES (1, 'Body', '', 'REGULAR')")
            execSQL(
                "INSERT INTO challenges (id, category_id, title, description, difficulty, is_custom) " +
                    "VALUES (57, 1, 'My own', '', 'EASY', 1)",
            )
            execSQL(
                "INSERT INTO cases (id, profile_id, challenge_id, status, is_daily, accepted_at, accepted_on, " +
                    "closed_at, closed_on, lux_earned) VALUES (1, 1, 57, 'OPEN', 0, 0, 20399, NULL, NULL, 0)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(2, ALL_MIGRATIONS)
        migrated.execSQL("PRAGMA foreign_keys = ON")
        migrated.execSQL("DELETE FROM challenges WHERE id = 57")
        assertThat(migrated.longs("SELECT count(*) FROM cases")).containsExactly(0L)
        migrated.close()
    }

    @Test
    fun `2 to 3 gives each profile a sigil seed equal to its pick seed, and keeps everything else`() {
        helper.createDatabase(2).apply {
            execSQL("INSERT INTO profiles (id, name, lux, pick_seed, created_at) VALUES (1, 'Guest', 63, 42, 0)")
            execSQL(
                "INSERT INTO cases (id, profile_id, challenge_id, status, is_daily, accepted_at, accepted_on, " +
                    "closed_at, closed_on, lux_earned) VALUES (1, 1, 1, 'CLOSED', 1, 1000, 20398, 2000, 20398, 15)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(3, ALL_MIGRATIONS)

        assertThat(migrated.longs("SELECT sigil_seed FROM profiles WHERE id = 1")).containsExactly(42L)
        assertThat(migrated.longs("SELECT pick_seed FROM profiles WHERE id = 1")).containsExactly(42L)
        assertThat(migrated.longs("SELECT lux FROM profiles WHERE id = 1")).containsExactly(63L)
        assertThat(migrated.longs("SELECT lux_earned FROM cases WHERE id = 1")).containsExactly(15L)
        migrated.close()
    }

    private fun SQLiteConnection.texts(sql: String): List<String?> {
        val statement = prepare(sql)
        val values = mutableListOf<String?>()
        while (statement.step()) values += if (statement.isNull(0)) null else statement.getText(0)
        statement.close()
        return values
    }

    private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")

    /** A version 3 file: a profile made at 1,000,000 ms, an own challenge, a case in each status, a commendation. */
    private fun fillVersion3() = helper.createDatabase(3).apply {
        execSQL(
            "INSERT INTO profiles (id, name, lux, pick_seed, created_at, sigil_seed) " +
                "VALUES (1, 'Guest', 63, 42, 1000000, 9)",
        )
        execSQL("INSERT INTO categories (id, name, description, kind) VALUES (1, 'Body', '', 'REGULAR')")
        execSQL("INSERT INTO categories (id, name, description, kind) VALUES (8, 'My cases', '', 'CUSTOM')")
        execSQL(
            "INSERT INTO challenges (id, category_id, title, description, difficulty, is_custom) " +
                "VALUES (1, 1, 'Stretch break', '', 'EASY', 0), (57, 8, 'Call grandma', '', 'EASY', 1)",
        )
        execSQL(
            "INSERT INTO cases (id, profile_id, challenge_id, status, is_daily, accepted_at, accepted_on, " +
                "closed_at, closed_on, lux_earned) VALUES " +
                "(1, 1, 1, 'CLOSED', 1, 2000000, 20398, 2500000, 20398, 15), " +
                "(2, 1, 1, 'OPEN', 0, 3000000, 20399, NULL, NULL, 0), " +
                "(3, 1, 1, 'DROPPED', 0, 4000000, 20399, NULL, NULL, 0), " +
                "(4, 1, 1, 'COLD', 0, 5000000, 20397, NULL, NULL, 0), " +
                "(5, 1, 57, 'OPEN', 0, 6000000, 20399, NULL, NULL, 0)",
        )
        execSQL(
            "INSERT INTO achievement_unlocks (profile_id, achievement_key, unlocked_at) " +
                "VALUES (1, 'first_case', 2500000)",
        )
        close()
    }

    @Test
    fun `3 to 4 keeps every case and gives cases and own challenges sync ids`() {
        fillVersion3()

        val migrated = helper.runMigrationsAndValidate(4, ALL_MIGRATIONS)

        assertThat(migrated.longs("SELECT id FROM cases ORDER BY id")).containsExactly(1L, 2L, 3L, 4L, 5L).inOrder()
        assertThat(migrated.longs("SELECT lux_earned FROM cases WHERE id = 1")).containsExactly(15L)
        assertThat(migrated.longs("SELECT lux FROM profiles WHERE id = 1")).containsExactly(63L)
        val ids = migrated.texts("SELECT sync_id FROM cases") +
            migrated.texts("SELECT sync_id FROM challenges WHERE is_custom = 1")
        assertThat(ids).hasSize(6)
        assertThat(ids.toSet()).hasSize(6)
        ids.forEach { assertThat(it).matches(uuid.pattern) }
        // Built-in challenges sync by their seed id.
        assertThat(migrated.texts("SELECT sync_id FROM challenges WHERE id = 1")).containsExactly(null)
        migrated.close()
    }

    @Test
    fun `3 to 4 dates each thing's last change from what it stores`() {
        fillVersion3()

        val migrated = helper.runMigrationsAndValidate(4, ALL_MIGRATIONS)

        // A closed case at its close, any other at its accept.
        assertThat(migrated.longs("SELECT updated_at FROM cases ORDER BY id"))
            .containsExactly(2500000L, 3000000L, 4000000L, 5000000L, 6000000L).inOrder()
        // The profile and the own challenge at the profile's creation.
        assertThat(migrated.longs("SELECT updated_at FROM profiles")).containsExactly(1000000L)
        assertThat(migrated.longs("SELECT updated_at FROM challenges WHERE id = 57")).containsExactly(1000000L)
        assertThat(migrated.texts("SELECT updated_at FROM challenges WHERE id = 1")).containsExactly(null)
        assertThat(migrated.texts("SELECT deleted_at FROM challenges WHERE id = 57")).containsExactly(null)
        migrated.close()
    }

    @Test
    fun `3 to 4 puts everything on the phone in the outbox, in the order it goes up`() {
        fillVersion3()

        val migrated = helper.runMigrationsAndValidate(4, ALL_MIGRATIONS)

        val kinds = listOf("PROFILE", "OWN_CHALLENGE") + List(5) { "CASE" } + "COMMENDATION"
        assertThat(migrated.texts("SELECT kind FROM outbox ORDER BY seq")).containsExactlyElementsIn(kinds).inOrder()
        assertThat(migrated.texts("SELECT entity FROM outbox WHERE kind = 'PROFILE'")).containsExactly("profile")
        assertThat(migrated.texts("SELECT entity FROM outbox WHERE kind = 'CASE' ORDER BY seq"))
            .containsExactlyElementsIn(migrated.texts("SELECT sync_id FROM cases ORDER BY id")).inOrder()
        assertThat(migrated.texts("SELECT entity FROM outbox WHERE kind = 'OWN_CHALLENGE'"))
            .containsExactlyElementsIn(migrated.texts("SELECT sync_id FROM challenges WHERE id = 57"))
        assertThat(migrated.texts("SELECT entity FROM outbox WHERE kind = 'COMMENDATION'"))
            .containsExactly("first_case")
        assertThat(migrated.longs("SELECT count(*) FROM sync_accounts")).containsExactly(0L)
        migrated.close()
    }

    @Test
    fun `3 to 4 on a phone with nothing on it leaves nothing waiting`() {
        helper.createDatabase(3).close()

        val migrated = helper.runMigrationsAndValidate(4, ALL_MIGRATIONS)

        assertThat(migrated.longs("SELECT count(*) FROM outbox")).containsExactly(0L)
        migrated.close()
    }

    @Test
    fun `4 to 5 keeps what waits, unparked, and every account with nothing yet from the server`() {
        helper.createDatabase(4).apply {
            execSQL("INSERT INTO outbox (seq, kind, entity) VALUES (1, 'PROFILE', 'profile'), (2, 'CASE', 'c-1')")
            execSQL("INSERT INTO sync_accounts (account, cursor, owns_ids) VALUES ('a-1', 41, 1)")
            close()
        }

        val migrated = helper.runMigrationsAndValidate(5, ALL_MIGRATIONS)

        assertThat(migrated.longs("SELECT seq FROM outbox WHERE parked = 0 ORDER BY seq"))
            .containsExactly(1L, 2L)
            .inOrder()
        assertThat(migrated.longs("SELECT cursor FROM sync_accounts WHERE owns_ids = 1")).containsExactly(41L)
        assertThat(migrated.texts("SELECT server_lux FROM sync_accounts")).containsExactly(null)
        assertThat(migrated.longs("SELECT on_leaderboard FROM sync_accounts")).containsExactly(0L)
        assertThat(migrated.longs("SELECT count(*) FROM sync_batch")).containsExactly(0L)
        migrated.close()
    }

    @Test
    fun `5 to 6 keeps every account, with no file start until a pull brings one`() {
        helper.createDatabase(5).apply {
            execSQL("INSERT INTO sync_accounts (account, cursor, owns_ids, server_lux) VALUES ('a-1', 41, 1, 58)")
            close()
        }

        val migrated = helper.runMigrationsAndValidate(6, ALL_MIGRATIONS)

        assertThat(migrated.longs("SELECT cursor FROM sync_accounts WHERE owns_ids = 1 AND server_lux = 58"))
            .containsExactly(41L)
        assertThat(migrated.texts("SELECT file_started_at FROM sync_accounts")).containsExactly(null)
        migrated.close()
    }
}
