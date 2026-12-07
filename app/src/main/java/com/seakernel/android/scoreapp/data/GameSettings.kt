package com.seakernel.android.scoreapp.data

import com.seakernel.android.scoreapp.database.entities.GameEntity
import org.threeten.bp.ZoneId
import org.threeten.bp.ZoneOffset
import org.threeten.bp.ZonedDateTime
import org.threeten.bp.format.DateTimeFormatter
import org.threeten.bp.format.FormatStyle

/**
 * Created by Calvin on 12/16/18.
 * Copyright © 2018 SeaKernel. All rights reserved.
 */
data class GameSettings(
    val id: Long? = null,
    val name: String = "",
    val created: ZonedDateTime = ZonedDateTime.now(),
    val lastPlayed: ZonedDateTime = created,
    val players: List<Player> = listOf(),
    val initialDealerId: Long? = players.firstOrNull()?.id,
    val hasDealer: Boolean = true,
    val showRounds: Boolean = false, // showRounds deprecated in favor of showRoundNotes
    val reversedScoring: Boolean = false,
    val maxScore: Double? = null,
    val maxRounds: Int? = null,
    // Only puts the notes button on the toolbar. Without it, the notes can still be shown from the menu.
    val showRoundNotes: Boolean = false,
    val useCalculator: Boolean = false,
    val roundCount: Int = 0, // Only loaded for the game list and game settings
    // How many players the game has. Only loaded for the game list, which counts them without loading [players].
    val playerCount: Int = 0,
) {

    constructor(settings: GameEntity, players: List<Player>) : this(
        id = settings.uid,
        name = settings.name,
        created = ZonedDateTime.parse(settings.created),
        // Stored in UTC, and shown in the device's time zone
        lastPlayed = ZonedDateTime.parse(settings.lastPlayed).withZoneSameInstant(ZoneId.systemDefault()),
        players = players,
        hasDealer = settings.hasDealer,
        showRounds = settings.showRounds,
        reversedScoring = settings.reversedScoring,
        maxScore = settings.maxScore,
        maxRounds = settings.maxRounds,
        showRoundNotes = settings.showRoundNotes,
        useCalculator = settings.useCalculator,
    )

    /** The last played date in the user's language and date order, created each time so language changes apply */
    val lastPlayedAt: String
        get() = lastPlayed.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

    /** These settings for a new game, not saved yet, created and last played now */
    fun asNewGame(): GameSettings {
        val now = ZonedDateTime.now()
        return copy(id = null, created = now, lastPlayed = now)
    }

    fun toGameEntity() =
        GameEntity(
            uid = id ?: 0,
            name = name,
            created = created.format(DATE_FORMATTER),
            hasDealer = hasDealer,
            showRounds = showRounds,
            reversedScoring = reversedScoring,
            maxScore = maxScore,
            maxRounds = maxRounds,
            showRoundNotes = showRoundNotes,
            useCalculator = useCalculator,
            lastPlayed = lastPlayed.format(LAST_PLAYED_FORMATTER),
        )

    companion object {
        val DATE_FORMATTER = DateTimeFormatter.ISO_DATE_TIME!!

        /**
         * When a game was last played, in UTC to the millisecond (2026-12-06T22:15:03.120Z). Every value has the same
         * width, so ordering them as text (in SQL) orders them by time, wherever and whenever they were played.
         */
        val LAST_PLAYED_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)
    }
}
