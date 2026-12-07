package com.seakernel.android.scoreapp.database.daos

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.seakernel.android.scoreapp.database.entities.GameEntity
import com.seakernel.android.scoreapp.database.entities.GamePlayerJoin
import com.seakernel.android.scoreapp.database.entities.PlayerEntity

/**
 * Created by Calvin on 12/21/18.
 * Copyright © 2018 SeaKernel. All rights reserved.
 */
@Dao
interface GamePlayerJoinDao {
    @Insert
    fun insertAll(joins: Array<GamePlayerJoin>)

    @Query(
        """
        SELECT ${PlayerEntity.COLUMN_ID}, ${PlayerEntity.COLUMN_NAME}, ${PlayerEntity.COLUMN_ARCHIVED}, ${PlayerEntity.COLUMN_COLOR}
        FROM ${PlayerEntity.TABLE_NAME}
        INNER JOIN ${GamePlayerJoin.TABLE_NAME}
        ON ${PlayerEntity.COLUMN_ID}=${GamePlayerJoin.COLUMN_PLAYER_ID}
        WHERE ${GamePlayerJoin.COLUMN_GAME_ID}=:gameId
        AND ${PlayerEntity.COLUMN_ARCHIVED}=0
        ORDER BY ${GamePlayerJoin.COLUMN_PLAYER_POSITION}
    """
    )
    fun getPlayersForGame(gameId: Long): List<PlayerEntity>

    /** The seats of the game's deleted (archived) players, which [getPlayersForGame] leaves out, in seat order */
    @Query(
        """
        SELECT ${GamePlayerJoin.TABLE_NAME}.*
        FROM ${GamePlayerJoin.TABLE_NAME}
        INNER JOIN ${PlayerEntity.TABLE_NAME}
        ON ${PlayerEntity.COLUMN_ID}=${GamePlayerJoin.COLUMN_PLAYER_ID}
        WHERE ${GamePlayerJoin.COLUMN_GAME_ID}=:gameId
        AND ${PlayerEntity.COLUMN_ARCHIVED}=1
        ORDER BY ${GamePlayerJoin.COLUMN_PLAYER_POSITION}
    """
    )
    fun getDeletedPlayersSeats(gameId: Long): List<GamePlayerJoin>

    /** [getPlayersForGame] for every game at once, in order of the game's id and then the seat */
    @Query(
        """
        SELECT ${PlayerEntity.COLUMN_ID}, ${PlayerEntity.COLUMN_NAME}, ${PlayerEntity.COLUMN_ARCHIVED}, ${PlayerEntity.COLUMN_COLOR},
            ${GamePlayerJoin.COLUMN_GAME_ID} AS ${GamePlayer.COLUMN_GAME_ID}
        FROM ${PlayerEntity.TABLE_NAME}
        INNER JOIN ${GamePlayerJoin.TABLE_NAME}
        ON ${PlayerEntity.COLUMN_ID}=${GamePlayerJoin.COLUMN_PLAYER_ID}
        WHERE ${PlayerEntity.COLUMN_ARCHIVED}=0
        ORDER BY ${GamePlayerJoin.COLUMN_GAME_ID}, ${GamePlayerJoin.COLUMN_PLAYER_POSITION}
    """
    )
    fun getPlayersForEveryGame(): List<GamePlayer>

    @Query(
        """
        SELECT ${GameEntity.ALL_COLUMNS}
        FROM ${GameEntity.TABLE_NAME}
        INNER JOIN ${GamePlayerJoin.TABLE_NAME}
        ON ${GameEntity.COLUMN_ID}=${GamePlayerJoin.COLUMN_GAME_ID}
        WHERE ${GamePlayerJoin.COLUMN_PLAYER_ID}=:playerId
        """
    )
    fun getGamesForPlayer(playerId: Long): List<GameEntity>

    @Update
    fun updatePlayerPositions(joins: Array<GamePlayerJoin>)

    @Query(
        """
       DELETE FROM ${GamePlayerJoin.TABLE_NAME}
       WHERE ${GamePlayerJoin.COLUMN_GAME_ID} = :gameId
       AND ${GamePlayerJoin.COLUMN_PLAYER_ID} IN (:playerIds)
    """
    )
    fun deleteAllPlayersForGame(gameId: Long, playerIds: LongArray)

    /** A player, and a game they're in */
    class GamePlayer {
        @Embedded
        lateinit var player: PlayerEntity

        @ColumnInfo(name = COLUMN_GAME_ID)
        var gameId: Long = 0

        companion object {
            const val COLUMN_GAME_ID = "game_id"
        }
    }
}
