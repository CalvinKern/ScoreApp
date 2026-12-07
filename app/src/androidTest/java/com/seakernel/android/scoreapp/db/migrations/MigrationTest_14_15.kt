package com.seakernel.android.scoreapp.db.migrations

import androidx.test.core.app.ApplicationProvider
import com.seakernel.android.scoreapp.data.GameSettings
import com.seakernel.android.scoreapp.database.migrations.Migration_14_15
import com.seakernel.android.scoreapp.db.DbTestHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.threeten.bp.ZonedDateTime

/** Instrumented test for migration from version 14 to 15, which stores when each game was last played in UTC */
@Suppress("ClassName")
class MigrationTest_14_15 {

    @Rule
    @JvmField
    val helper = DbTestHelper.migrationTestHelper

    @After
    fun tearDown() {
        ApplicationProvider.getApplicationContext<android.content.Context>().deleteDatabase(DB)
    }

    @Test
    fun lastPlayedBecomesUtc() {
        val played = mapOf(
            // The app's format: the time, its offset, and the zone's name
            1L to "2026-11-29T14:03:12.123-07:00[America/Denver]",
            // Just before the fall daylight saving change, and just after it: 01:30 was first, though its text is later
            2L to "2026-11-01T01:30:00-06:00",
            3L to "2026-11-01T01:10:00-07:00",
            // Nanoseconds, from a newer phone's clock
            4L to "2026-12-06T22:15:03.120456789Z",
            // Not a time SQLite can read, which stays as it was
            5L to "garbage",
        )
        helper.createDatabase(DB, 14).apply {
            for ((id, time) in played) {
                execSQL(
                    "INSERT INTO games VALUES ($id, 'Game $id', '2026-01-01T00:00:00-07:00', 0, 0, 0, NULL, NULL, 0, 0, " +
                        "'$time')"
                )
            }
            close()
        }

        // Also checks the schema, index and all
        val db = helper.runMigrationsAndValidate(DB, 15, true, Migration_14_15())

        val after = db.query("SELECT uid, lastPlayed FROM games ORDER BY uid").use { c ->
            List(c.count) { c.moveToPosition(it); c.getLong(0) to c.getString(1) }
        }.toMap()
        assertEquals(
            mapOf(
                1L to "2026-11-29T21:03:12.123Z",
                2L to "2026-11-01T07:30:00.000Z",
                3L to "2026-11-01T08:10:00.000Z",
                4L to "2026-12-06T22:15:03.120Z",
                5L to "garbage",
            ),
            after,
        )
        // The same instant as the app's own format gives
        assertEquals(
            ZonedDateTime.parse(played.getValue(1)).format(GameSettings.LAST_PLAYED_FORMATTER),
            after.getValue(1),
        )
        // Ordered by time now: 3 was played after 2
        val order = db.query("SELECT uid FROM games WHERE uid IN (2, 3) ORDER BY lastPlayed DESC").use { c ->
            List(c.count) { c.moveToPosition(it); c.getLong(0) }
        }
        assertEquals(listOf(3L, 2L), order)
        db.close()
    }

    companion object {
        private const val DB = "migration_14_15"
    }
}
