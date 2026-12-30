package com.seakernel.android.scoreapp.database.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.seakernel.android.scoreapp.database.entities.GameEntity

/**
 * Adds when each game was last played, so its date can be when it was created. Existing games' date was when they were
 * last played, so it fills the new column, and stays as their created date since the real one isn't known.
 */
@Suppress("ClassName")
class Migration_13_14 : Migration(13, 14) {

    override fun migrate(db: SupportSQLiteDatabase) {
        if (db.hasColumn(GameEntity.TABLE_NAME, GameEntity.COLUMN_LAST_PLAYED)) return
        db.execSQL(
            "ALTER TABLE `${GameEntity.TABLE_NAME}` ADD COLUMN `${GameEntity.COLUMN_LAST_PLAYED}` TEXT NOT NULL DEFAULT ''"
        )
        db.execSQL(
            "UPDATE `${GameEntity.TABLE_NAME}` SET `${GameEntity.COLUMN_LAST_PLAYED}` = `${GameEntity.COLUMN_CREATED}`"
        )
    }
}
