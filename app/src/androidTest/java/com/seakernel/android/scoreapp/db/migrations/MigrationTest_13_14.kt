package com.seakernel.android.scoreapp.db.migrations

import com.seakernel.android.scoreapp.database.entities.GameEntity
import com.seakernel.android.scoreapp.database.migrations.Migration_13_14
import com.seakernel.android.scoreapp.db.DbTestHelper
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import kotlin.jvm.Throws

/**
 * Instrumented test for migration from version 13 to 14, which adds when each game was last played.
 */
@Suppress("ClassName")
class MigrationTest_13_14 {

    @Rule
    @JvmField
    val helper = DbTestHelper.migrationTestHelper

    @Test
    @Throws(IOException::class)
    fun migrate13_14() {
        DbTestHelper.createDatabaseAndMigrate(helper, 13, 14, Migration_13_14()) { db ->
            // runMigrationsAndValidate already validates the schema. Each game was last played on its date, which the
            // database (opened at the newest version) has in UTC since version 15.
            val created = GameEntity.COLUMN_CREATED
            val createdInUtc = "strftime('%Y-%m-%dT%H:%M:%fZ', substr($created, 1, instr($created || '[', '[') - 1))"
            db.openHelper.readableDatabase.query(
                "SELECT COUNT(*), SUM(${GameEntity.COLUMN_LAST_PLAYED} IN ($created, $createdInUtc)) " +
                    "FROM ${GameEntity.TABLE_NAME}"
            ).use { cursor ->
                cursor.moveToFirst()
                assert(cursor.getInt(0) > 0)
                assertEquals(cursor.getInt(0), cursor.getInt(1))
            }
        }
    }

    @Test
    @Throws(IOException::class)
    fun migrate13_14_whenColumnAlreadyExists() {
        DbTestHelper.createDatabaseAndMigrate(helper, 13, 14, Migration_13_14()) { db ->
            val database = db.openHelper.writableDatabase
            database.execSQL("UPDATE ${GameEntity.TABLE_NAME} SET ${GameEntity.COLUMN_LAST_PLAYED} = 'later'")

            // Running it again skips adding the column instead of failing, and keeps what was stored in it
            Migration_13_14().migrate(database)

            database.query(
                "SELECT COUNT(*) FROM ${GameEntity.TABLE_NAME} WHERE ${GameEntity.COLUMN_LAST_PLAYED} = 'later'"
            ).use { cursor ->
                cursor.moveToFirst()
                assert(cursor.getInt(0) > 0)
            }
        }
    }
}
