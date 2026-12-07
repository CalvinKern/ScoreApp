package com.seakernel.android.scoreapp.database.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.seakernel.android.scoreapp.database.entities.GameEntity

/**
 * Stores when each game was last played in UTC, in one format (GameSettings.LAST_PLAYED_FORMATTER), and indexes it.
 * It was the local time with its offset (2026-11-01T01:30:00-06:00[America/Denver]), and ordering those as text isn't
 * ordering them by time across a daylight saving change or time zones.
 */
@Suppress("ClassName")
class Migration_14_15 : Migration(14, 15) {

    override fun migrate(db: SupportSQLiteDatabase) {
        val column = GameEntity.COLUMN_LAST_PLAYED
        // SQLite reads the time and its offset, but not the zone's name in brackets after them. %f is the seconds with
        // milliseconds (03.120). A value it can't read is left as it was, instead of failing the update.
        val withoutZoneName = "substr($column, 1, instr($column || '[', '[') - 1)"
        db.execSQL(
            "UPDATE `${GameEntity.TABLE_NAME}` " +
                "SET `$column` = IFNULL(strftime('%Y-%m-%dT%H:%M:%fZ', $withoutZoneName), `$column`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_${GameEntity.TABLE_NAME}_$column` ON `${GameEntity.TABLE_NAME}` (`$column`)"
        )
    }
}
