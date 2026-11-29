package com.seakernel.android.scoreapp.game.classic

import com.seakernel.android.scoreapp.data.Game
import com.seakernel.android.scoreapp.data.GameSettings
import com.seakernel.android.scoreapp.data.Player
import com.seakernel.android.scoreapp.data.Round
import com.seakernel.android.scoreapp.data.Score
import com.spotify.mobius.Effects
import com.spotify.mobius.Next

/**
 * Created by Calvin on 12/16/18.
 * Copyright © 2018 SeaKernel. All rights reserved.
 */

sealed class GameEvent {
    data object RequestLoad : GameEvent()
    data object RequestNewGame : GameEvent()
    data object RequestCreateRound : GameEvent()
    data class RequestSaveRound(val round: Round) : GameEvent()
    data class Loaded(val game: Game) : GameEvent()
    data class RoundSaved(val round: Round) : GameEvent()
    data class ScoreSaved(val roundId: Long, val score: Score) : GameEvent()
    data class UpdateScore(
        val roundId: Long,
        val playerId: Long,
        val score: Double,
        val input: String?,
    ) : GameEvent()

    /** A player's note for a round, typed into the table while it shows notes */
    data class UpdateNote(val roundId: Long, val playerId: Long, val note: String) : GameEvent()

    data class ScoreFocused(val scoreId: Long) : GameEvent()
    data class ScoreFocusLost(val scoreId: Long) : GameEvent()
    data object RequestFinishGame : GameEvent()

    /** Switches the table between showing scores and showing each round's notes */
    data object ToggleNotes : GameEvent()

    /** Starts or stops deleting rounds, where the table is read-only and each round has a delete button */
    data object ToggleDeleteRounds : GameEvent()

    /** Deletes a round, tapped while deleting rounds */
    data class DeleteRound(val roundId: Long) : GameEvent()

    /**
     * Puts back a deleted round, from the deleted round's undo
     *
     * @param wasLastRound whether it was the game's last round, so an empty round took its place
     */
    data class UndoDeleteRound(val round: Round, val wasLastRound: Boolean) : GameEvent()
}

sealed class GameEffect {
    data object FetchData : GameEffect()
    data class SaveRound(val gameId: Long, val round: Round) : GameEffect()
    data class SaveScore(val roundId: Long, val score: Score) : GameEffect()
    data class SaveNote(val roundId: Long, val score: Score) : GameEffect()
    data class NewGame(val gameId: Long, val initialPlayerId: Long?) : GameEffect()
    data object ShowFinishGame : GameEffect()

    /**
     * @param roundNumber the round's position in the game, starting at 1, as the table showed it
     * @param wasLastRound whether no rounds are left, so the game needs a new empty round
     */
    data class DeleteRound(val round: Round, val roundNumber: Int, val wasLastRound: Boolean) : GameEffect()

    /**
     * Saves the deleted round again as a new round, with its own number so it goes back in its place
     *
     * @param replaceRoundId the empty round that took the place of the last round deleted, deleted in its place
     */
    data class RestoreRound(val gameId: Long, val round: Round, val replaceRoundId: Long?) : GameEffect()
}

/**
 * @param focusedScoreId the score whose cell has focus, the score's or its note's (when [showNotes])
 * @param showNotes whether the table shows each round's notes instead of the scores
 * @param isDeletingRounds whether the table is read-only, with a button to delete each round. The table shows the
 * scores then, and goes back to the scores or the notes ([showNotes]) once done.
 */
data class GameModel(
    val settings: GameSettings = GameSettings(),
    val rounds: List<Round> = emptyList(),
    val playerTotals: Map<Long, Double> = emptyMap(),
    val leadPlayerIds: List<Long> = emptyList(),
    val focusedScoreId: Long? = null,
    val isGoalReached: Boolean = false,
    val showNotes: Boolean = false,
    val isDeletingRounds: Boolean = false,
) {

    /**
     * Whether any player's total has reached the max score. Totals start at 0, so a positive max score is reached
     * going up and a negative one going down. The game ends when someone reaches it in both scoring modes, reversed
     * scoring only changes the leader.
     */
    fun hasReachedGoalScore(): Boolean {
        val maxScore = settings.maxScore?.takeIf { it != 0.0 } ?: return false
        return playerTotals.values.any { if (maxScore > 0) it >= maxScore else it <= maxScore }
    }

    companion object {

        /** Nothing was entered for the score: no score, no input, and no note */
        private fun Score.isBlank() = value == 0.0 && input == null && metadata.isEmpty()

        private fun calculateTotals(rounds: List<Round>): Map<Long, Double> {
            val totalsMap = mutableMapOf<Long, Double>()
            rounds.forEach { round ->
                round.scores.forEach { score ->
                    score.player.id?.let { totalsMap[it] = (totalsMap[it] ?: 0.0) + score.value }
                }
            }
            return totalsMap
        }

        private fun calculateLeadPlayerIds(settings: GameSettings, totals: Map<Long, Double>): List<Long> {
            if (totals.isEmpty()) return emptyList()

            val leadPlayerIds = mutableListOf<Long>()
            var leadScore: Double? = null

            totals.forEach { (playerId, score) ->
                if (leadScore == null) {
                    leadScore = score
                    leadPlayerIds.add(playerId)
                } else {
                    val isBetter = if (settings.reversedScoring) score < leadScore else score > leadScore
                    val isTied = score == leadScore

                    if (isBetter) {
                        leadScore = score
                        leadPlayerIds.clear()
                        leadPlayerIds.add(playerId)
                    } else if (isTied) {
                        leadPlayerIds.add(playerId)
                    }
                }
            }

            // Don't show a lead player if everyone is tied
            return if (leadPlayerIds.size == totals.size) {
                emptyList()
            } else {
                leadPlayerIds
            }
        }

        private fun checkGoalReached(model: GameModel): Boolean {
            // A limit of 0 would end the game before it starts, so treat it as no limit
            val maxRounds = model.settings.maxRounds?.takeIf { it > 0 }
            if (maxRounds != null && model.rounds.size >= maxRounds) {
                return true
            }

            return model.hasReachedGoalScore()
        }

        private fun updateComputedFields(model: GameModel): GameModel {
            val totals = calculateTotals(model.rounds)
            val leadPlayerIds = calculateLeadPlayerIds(model.settings, totals)
            val newModel = model.copy(playerTotals = totals, leadPlayerIds = leadPlayerIds)
            return newModel.copy(isGoalReached = checkGoalReached(newModel))
        }

        private fun getNextDealer(model: GameModel): Player? {
            if (model.rounds.isEmpty()) return null

            val lastRound = model.rounds.last()
            if (lastRound.scores.isEmpty()) return null // No players left in the game

            val nextIndex =
                (lastRound.scores.indexOfFirst { it.player == lastRound.dealer } + 1) % lastRound.scores.size
            return lastRound.scores[nextIndex].player
        }

        fun createDefault(): GameModel {
            return GameModel()
        }

        fun update(model: GameModel, event: GameEvent): Next<GameModel, GameEffect> {
            return when (event) {
                is GameEvent.Loaded -> {
                    val oldFocusedScoreId = model.focusedScoreId
                    val newRounds = event.game.rounds

                    var newFocusedScoreId = oldFocusedScoreId

                    if (oldFocusedScoreId != null && newRounds.none { r -> r.scores.any { it.id == oldFocusedScoreId } }) {
                        // The focused score is gone, find where it used to be
                        var oldScoreIndex = 0
                        val oldFocusedRoundIndex =
                            model.rounds.indexOfFirst { r ->
                                val index = r.scores.indexOfFirst { it.id == oldFocusedScoreId }
                                if (index >= 0) {
                                    oldScoreIndex = index
                                }
                                index >= 0
                            }

                        if (oldFocusedRoundIndex != -1) {
                            // Try to focus the round at the same index in the new list (which is the "next" round)
                            newFocusedScoreId = if (oldFocusedRoundIndex < newRounds.size) {
                                newRounds[oldFocusedRoundIndex].scores.getOrNull(oldScoreIndex)?.id
                            } else if (newRounds.isNotEmpty()) {
                                // If it was the last round, focus the new last round
                                newRounds.last().scores.getOrNull(oldScoreIndex)?.id
                            } else {
                                null
                            }
                        }
                    }

                    val newModel = updateComputedFields(
                        model.copy(
                            settings = event.game.settings,
                            rounds = newRounds,
                            focusedScoreId = newFocusedScoreId,
                        )
                    )
                    Next.next(newModel)
                }
                is GameEvent.RequestLoad -> Next.dispatch(
                    Effects.effects(
                        GameEffect.FetchData
                    )
                )
                is GameEvent.RequestNewGame -> {
                    Next.dispatch(
                        Effects.effects(
                            GameEffect.NewGame(
                                model.settings.id!!,
                                getNextDealer(model)?.id ?: model.settings.initialDealerId
                            )
                        )
                    )
                }
                is GameEvent.RequestSaveRound -> Next.dispatch(
                    Effects.effects(
                        GameEffect.SaveRound(
                            model.settings.id!!,
                            event.round
                        )
                    )
                )
                GameEvent.RequestCreateRound -> {
                    val lastRound = model.rounds.last()
                    Next.dispatch(Effects.effects(
                        GameEffect.SaveRound(
                            model.settings.id!!,
                            Round(
                                null,
                                getNextDealer(model),
                                lastRound.number + 1,
                                lastRound.scores.map { Score(player = it.player) }
                            )
                        )
                    ))
                }
                is GameEvent.RoundSaved -> {
                    val rounds = model.rounds.toMutableList()
                    val index = rounds.indexOfFirst { it.id == event.round.id }
                    val isNewRound = index < 0
                    if (!isNewRound) {
                        rounds.removeAt(index)
                        rounds.add(index, event.round)
                    } else {
                        rounds.add(event.round)
                    }

                    val focusedScoreId = if (isNewRound) {
                        event.round.scores.firstOrNull()?.id
                    } else {
                        model.focusedScoreId
                    }

                    val newModel = updateComputedFields(
                        model.copy(
                            rounds = rounds,
                            focusedScoreId = focusedScoreId,
                        )
                    )
                    Next.next(newModel)
                }
                is GameEvent.ScoreSaved -> {
                    // The round (or the player) can be gone by the time the save finishes, e.g. deleted rounds
                    // loading first, and then there's nothing left to update
                    val index = model.rounds.indexOfFirst { it.id == event.roundId }
                    val scoreIndex = model.rounds.getOrNull(index)?.scores?.indexOfFirst { it.id == event.score.id }
                    if (scoreIndex == null || scoreIndex < 0) return Next.noChange()

                    val rounds = model.rounds.toMutableList()
                    val round = rounds[index].let {
                        val scores = it.scores.toMutableList()
                        scores[scoreIndex] = event.score
                        it.copy(scores = scores)
                    }
                    rounds[index] = round
                    val newModel = updateComputedFields(model.copy(rounds = rounds))
                    Next.next(newModel)
                }
                is GameEvent.UpdateScore -> {
                    val round = model.rounds.firstOrNull { it.id == event.roundId }
                    val score = round?.scores?.firstOrNull { it.player.id == event.playerId }
                        ?.copy(value = event.score, input = event.input)

                    if (score != null) {
                        Next.dispatch(
                            Effects.effects(
                                GameEffect.SaveScore(
                                    event.roundId,
                                    score
                                )
                            )
                        )
                    } else {
                        Next.noChange()
                    }
                }
                is GameEvent.UpdateNote -> {
                    val roundIndex = model.rounds.indexOfFirst { it.id == event.roundId }
                    val round = model.rounds.getOrNull(roundIndex)
                    val scoreIndex = round?.scores?.indexOfFirst { it.player.id == event.playerId } ?: -1
                    val score = round?.scores?.getOrNull(scoreIndex)
                    if (round == null || score == null || score.metadata == event.note) return Next.noChange()

                    // Kept right away (not only once it's saved), so each change is checked against the last one
                    // typed, even before the save of the one before it finishes
                    val noted = score.copy(metadata = event.note)
                    val rounds = model.rounds.toMutableList()
                    rounds[roundIndex] = round.copy(scores = round.scores.toMutableList().apply { set(scoreIndex, noted) })
                    Next.next(model.copy(rounds = rounds), Effects.effects(GameEffect.SaveNote(event.roundId, noted)))
                }
                // Focus is dropped, so no score or note is focused again as the table changes what it shows
                GameEvent.ToggleNotes -> Next.next(model.copy(showNotes = !model.showNotes, focusedScoreId = null))
                GameEvent.ToggleDeleteRounds ->
                    Next.next(model.copy(isDeletingRounds = !model.isDeletingRounds, focusedScoreId = null))
                is GameEvent.DeleteRound -> {
                    // Taken out right away, so a second tap on the same round (before it's deleted) does nothing
                    val index = model.rounds.indexOfFirst { it.id == event.roundId }
                    if (index < 0) return Next.noChange()
                    val rounds = model.rounds.toMutableList()
                    val round = rounds.removeAt(index)
                    Next.next(
                        updateComputedFields(model.copy(rounds = rounds)),
                        Effects.effects(GameEffect.DeleteRound(round, index + 1, rounds.isEmpty())),
                    )
                }
                is GameEvent.UndoDeleteRound -> {
                    val gameId = model.settings.id ?: return Next.noChange()
                    // Deleting the last round left an empty one in its place, which the round goes back over (unless
                    // it was played since). Any other empty round was added by the player, and stays.
                    val placeholder = model.rounds.singleOrNull()
                        ?.takeIf { round -> event.wasLastRound && round.scores.all { it.isBlank() } }
                    Next.dispatch(Effects.effects(GameEffect.RestoreRound(gameId, event.round, placeholder?.id)))
                }
                is GameEvent.ScoreFocused -> Next.next(model.copy(focusedScoreId = event.scoreId))
                is GameEvent.ScoreFocusLost -> {
                    if (model.focusedScoreId == event.scoreId) {
                        Next.next(model.copy(focusedScoreId = null))
                    } else {
                        Next.noChange()
                    }
                }
                is GameEvent.RequestFinishGame ->
                    model.settings.id?.let {
                        Next.dispatch(Effects.effects(GameEffect.ShowFinishGame))
                    } ?: Next.noChange()
            }
        }
    }
}
