package com.seakernel.android.scoreapp

import com.seakernel.android.scoreapp.data.Game
import com.seakernel.android.scoreapp.data.GameSettings
import com.seakernel.android.scoreapp.data.Player
import com.seakernel.android.scoreapp.data.Round
import com.seakernel.android.scoreapp.data.Score
import com.seakernel.android.scoreapp.game.classic.GameEffect
import com.seakernel.android.scoreapp.game.classic.GameEvent
import com.seakernel.android.scoreapp.game.classic.GameModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameModelTest {

    private val alice = Player(id = 1, name = "Alice")
    private val bob = Player(id = 2, name = "Bob")
    private val carol = Player(id = 3, name = "Carol")
    private val players = listOf(alice, bob, carol)

    private var nextScoreId = 1L

    /** Each round is a list of scores in player order */
    private fun loadGame(settings: GameSettings, vararg rounds: List<Double>): GameModel {
        val game = Game(
            settings = settings,
            rounds = rounds.mapIndexed { index, values ->
                Round(
                    id = index + 1L,
                    number = index,
                    scores = values.mapIndexed { playerIndex, value ->
                        Score(id = nextScoreId++, player = players[playerIndex], value = value)
                    }
                )
            }
        )
        return GameModel.update(GameModel(), GameEvent.Loaded(game)).modelUnsafe()
    }

    private fun settings(
        reversedScoring: Boolean = false,
        maxScore: Double? = null,
        maxRounds: Int? = null,
    ) = GameSettings(
        id = 1,
        name = "Test",
        players = players,
        reversedScoring = reversedScoring,
        maxScore = maxScore,
        maxRounds = maxRounds,
    )

    @Test
    fun totalsAreSummedPerPlayer() {
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0), listOf(10.0, 0.0, -5.0))

        assertEquals(mapOf(1L to 11.0, 2L to 2.0, 3L to -2.0), model.playerTotals)
    }

    @Test
    fun leadIsHighestScore() {
        val model = loadGame(settings(), listOf(5.0, 9.0, 1.0))

        assertEquals(listOf(bob.id), model.leadPlayerIds)
    }

    @Test
    fun leadIsLowestScoreWhenReversed() {
        val model = loadGame(settings(reversedScoring = true), listOf(5.0, 9.0, 1.0))

        assertEquals(listOf(carol.id), model.leadPlayerIds)
    }

    @Test
    fun tiedLeadersAreAllShown() {
        val model = loadGame(settings(), listOf(9.0, 9.0, 1.0))

        assertEquals(listOf(alice.id, bob.id), model.leadPlayerIds)
    }

    @Test
    fun noLeadWhenEveryoneIsTied() {
        val model = loadGame(settings(), listOf(4.0, 4.0, 4.0))

        assertTrue(model.leadPlayerIds.isEmpty())
    }

    @Test
    fun goalNotReachedWithoutLimits() {
        val model = loadGame(settings(), listOf(500.0, 0.0, 0.0))

        assertFalse(model.isGoalReached)
    }

    @Test
    fun goalReachedWhenAPlayerReachesMaxScore() {
        assertFalse(loadGame(settings(maxScore = 100.0), listOf(99.0, 0.0, 0.0)).isGoalReached)
        assertTrue(loadGame(settings(maxScore = 100.0), listOf(100.0, 0.0, 0.0)).isGoalReached)
    }

    @Test
    fun reversedGoalNotReachedAtTheStart() {
        // Everyone starts at 0, which used to count as being under the max score
        val model = loadGame(settings(reversedScoring = true, maxScore = 100.0), listOf(0.0, 0.0, 0.0))

        assertFalse(model.isGoalReached)
        assertFalse(model.hasReachedGoalScore())
    }

    @Test
    fun reversedGoalReachedWhenAPlayerReachesMaxScore() {
        val model = loadGame(
            settings(reversedScoring = true, maxScore = 100.0),
            listOf(60.0, 20.0, 10.0),
            listOf(45.0, 5.0, 10.0),
        )

        assertTrue(model.isGoalReached)
        // The player that reached the max score is losing, the lowest score is still the leader
        assertEquals(listOf(carol.id), model.leadPlayerIds)
    }

    @Test
    fun goalReachedAtMaxRounds() {
        val oneRound = listOf(listOf(0.0, 0.0, 0.0))
        val twoRounds = oneRound + listOf(listOf(0.0, 0.0, 0.0))

        assertFalse(loadGame(settings(maxRounds = 2), *oneRound.toTypedArray()).isGoalReached)
        assertTrue(loadGame(settings(maxRounds = 2), *twoRounds.toTypedArray()).isGoalReached)
    }

    @Test
    fun zeroLimitsAreIgnored() {
        assertFalse(loadGame(settings(maxRounds = 0), listOf(0.0, 0.0, 0.0)).isGoalReached)
        assertFalse(loadGame(settings(maxScore = 0.0), listOf(0.0, 0.0, 0.0)).isGoalReached)
    }

    @Test
    fun negativeGoalNotReachedAtTheStart() {
        val model = loadGame(settings(maxScore = -50.0), listOf(0.0, 0.0, 0.0))

        assertFalse(model.isGoalReached)
        assertFalse(model.hasReachedGoalScore())
    }

    @Test
    fun negativeGoalReachedWhenAPlayerGoesDownToIt() {
        assertFalse(loadGame(settings(maxScore = -50.0), listOf(-49.0, 0.0, 10.0)).isGoalReached)
        assertTrue(loadGame(settings(maxScore = -50.0), listOf(-50.0, 0.0, 10.0)).isGoalReached)

        val model = loadGame(settings(maxScore = -50.0), listOf(-60.0, 0.0, 10.0))
        assertTrue(model.isGoalReached)
        // The player that reached it is losing, the highest score is still the leader
        assertEquals(listOf(carol.id), model.leadPlayerIds)
    }

    @Test
    fun reversedNegativeGoalIsWonByThePlayerThatReachesIt() {
        val model = loadGame(settings(reversedScoring = true, maxScore = -50.0), listOf(-55.0, -10.0, 0.0))

        assertTrue(model.isGoalReached)
        assertEquals(listOf(alice.id), model.leadPlayerIds)
    }

    @Test
    fun goalsAreOnlyReachedInTheirDirection() {
        // Going down past 0 doesn't reach a positive target, and going up doesn't reach a negative one
        assertFalse(loadGame(settings(maxScore = 100.0), listOf(-500.0, 0.0, 0.0)).isGoalReached)
        assertFalse(loadGame(settings(maxScore = -100.0), listOf(500.0, 0.0, 0.0)).isGoalReached)
    }

    @Test
    fun requestFinishGameShowsFinishDialog() {
        val model = loadGame(settings(maxRounds = 1), listOf(0.0, 0.0, 0.0))
        val next = GameModel.update(model, GameEvent.RequestFinishGame)

        assertEquals(setOf(GameEffect.ShowFinishGame), next.effects())
    }

    @Test
    fun requestFinishGameIgnoredBeforeLoading() {
        val next = GameModel.update(GameModel(), GameEvent.RequestFinishGame)

        assertFalse(next.hasModel())
        assertTrue(next.effects().isEmpty())
    }

    @Test
    fun requestNewGameWithoutPlayersHasNoNextDealer() {
        // Every player was deleted, so the rounds have no scores left
        val model = loadGame(settings().copy(players = emptyList(), initialDealerId = null), emptyList())
        val next = GameModel.update(model, GameEvent.RequestNewGame)

        assertEquals(setOf(GameEffect.NewGame(1, null)), next.effects())
    }

    @Test
    fun scoreSavedUpdatesTheTotals() {
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0))
        val score = model.rounds[0].scores[1].copy(value = 20.0)
        val next = GameModel.update(model, GameEvent.ScoreSaved(roundId = 1, score = score))

        assertEquals(mapOf(1L to 1.0, 2L to 20.0, 3L to 3.0), next.modelUnsafe().playerTotals)
    }

    @Test
    fun scoreSavedForADeletedRoundIsIgnored() {
        // The round was deleted (and the game loaded again) before its score finished saving
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0))
        val score = Score(id = 999, player = bob, value = 20.0)
        val next = GameModel.update(model, GameEvent.ScoreSaved(roundId = 42, score = score))

        assertFalse(next.hasModel())
        assertTrue(next.effects().isEmpty())
    }

    @Test
    fun toggleNotesSwitchesTheTableAndDropsTheFocus() {
        val model = GameModel.update(loadGame(settings(), listOf(1.0, 2.0, 3.0)), GameEvent.ScoreFocused(2))
            .modelUnsafe()

        val notes = GameModel.update(model, GameEvent.ToggleNotes).modelUnsafe()
        assertTrue(notes.showNotes)
        assertEquals(null, notes.focusedScoreId)

        assertFalse(GameModel.update(notes, GameEvent.ToggleNotes).modelUnsafe().showNotes)
    }

    @Test
    fun toggleDeleteRoundsSwitchesTheModeAndDropsTheFocus() {
        val model = GameModel.update(loadGame(settings(), listOf(1.0, 2.0, 3.0)), GameEvent.ScoreFocused(2))
            .modelUnsafe()

        val deleting = GameModel.update(model, GameEvent.ToggleDeleteRounds).modelUnsafe()
        assertTrue(deleting.isDeletingRounds)
        assertEquals(null, deleting.focusedScoreId)

        assertFalse(GameModel.update(deleting, GameEvent.ToggleDeleteRounds).modelUnsafe().isDeletingRounds)
    }

    @Test
    fun toggleDeleteRoundsKeepsTheNotesShowingForAfterward() {
        val notes = GameModel.update(loadGame(settings(), listOf(1.0, 2.0, 3.0)), GameEvent.ToggleNotes).modelUnsafe()
        val deleting = GameModel.update(notes, GameEvent.ToggleDeleteRounds).modelUnsafe()
        val done = GameModel.update(deleting, GameEvent.ToggleDeleteRounds).modelUnsafe()

        assertTrue(done.showNotes)
    }

    @Test
    fun deleteRoundTakesItOutOfTheTotalsAndDeletesIt() {
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0), listOf(10.0, 20.0, 30.0), listOf(5.0, 0.0, 0.0))
        val next = GameModel.update(model, GameEvent.DeleteRound(2))

        assertEquals(listOf(1L, 3L), next.modelUnsafe().rounds.map { it.id })
        assertEquals(mapOf(1L to 6.0, 2L to 2.0, 3L to 3.0), next.modelUnsafe().playerTotals)
        // Carol led before, with the deleted round
        assertEquals(listOf(carol.id), model.leadPlayerIds)
        assertEquals(listOf(alice.id), next.modelUnsafe().leadPlayerIds)
        assertEquals(setOf(GameEffect.DeleteRound(model.rounds[1], 2, wasLastRound = false)), next.effects())
    }

    @Test
    fun deletingTheLastRoundAsksForANewOne() {
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0))
        val next = GameModel.update(model, GameEvent.DeleteRound(1))

        assertTrue(next.modelUnsafe().rounds.isEmpty())
        assertEquals(setOf(GameEffect.DeleteRound(model.rounds[0], 1, wasLastRound = true)), next.effects())
    }

    @Test
    fun deletingARoundAlreadyDeletedDoesNothing() {
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0), listOf(10.0, 20.0, 30.0))
        val deleted = GameModel.update(model, GameEvent.DeleteRound(2)).modelUnsafe()
        val next = GameModel.update(deleted, GameEvent.DeleteRound(2))

        assertFalse(next.hasModel())
        assertTrue(next.effects().isEmpty())
    }

    @Test
    fun deletingARoundCanUndoReachingTheTarget() {
        val model = loadGame(settings(maxScore = 20.0), listOf(5.0, 0.0, 0.0), listOf(20.0, 0.0, 0.0))
        assertTrue(model.isGoalReached)

        assertFalse(GameModel.update(model, GameEvent.DeleteRound(2)).modelUnsafe().isGoalReached)
    }

    @Test
    fun undoDeleteRoundRestoresIt() {
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0), listOf(10.0, 20.0, 30.0))
        val round = model.rounds[1]
        val deleted = GameModel.update(model, GameEvent.DeleteRound(2)).modelUnsafe()
        val next = GameModel.update(deleted, GameEvent.UndoDeleteRound(round, wasLastRound = false))

        assertFalse(next.hasModel())
        assertEquals(setOf(GameEffect.RestoreRound(1, round, replaceRoundId = null)), next.effects())
    }

    @Test
    fun undoDeletingTheLastRoundReplacesTheEmptyRoundLeftInItsPlace() {
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0))
        val round = model.rounds[0]
        // The game loads again with a new empty round once its last round is deleted
        val empty = loadGame(settings(), listOf(0.0, 0.0, 0.0))
        val next = GameModel.update(empty, GameEvent.UndoDeleteRound(round, wasLastRound = true))

        assertEquals(setOf(GameEffect.RestoreRound(1, round, replaceRoundId = empty.rounds[0].id)), next.effects())
    }

    @Test
    fun undoKeepsAnEmptyRoundThePlayerAdded() {
        // The round after the deleted one was added and not played yet, so it's left alone
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0), listOf(0.0, 0.0, 0.0))
        val round = model.rounds[0]
        val deleted = GameModel.update(model, GameEvent.DeleteRound(round.id!!)).modelUnsafe()
        val next = GameModel.update(deleted, GameEvent.UndoDeleteRound(round, wasLastRound = false))

        assertEquals(setOf(GameEffect.RestoreRound(1, round, replaceRoundId = null)), next.effects())
    }

    @Test
    fun undoKeepsAnEmptyRoundThatHasANote() {
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0))
        val round = model.rounds[0]
        val empty = loadGame(settings(), listOf(0.0, 0.0, 0.0))
        val noted = GameModel.update(empty, GameEvent.UpdateNote(empty.rounds[0].id!!, bob.id!!, "Skipped")).modelUnsafe()
        val next = GameModel.update(noted, GameEvent.UndoDeleteRound(round, wasLastRound = true))

        assertEquals(setOf(GameEffect.RestoreRound(1, round, replaceRoundId = null)), next.effects())
    }

    @Test
    fun updateNoteKeepsTheNoteAndSavesIt() {
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0))
        val next = GameModel.update(model, GameEvent.UpdateNote(roundId = 1, playerId = 2, note = "Phase 3"))

        val noted = model.rounds[0].scores[1].copy(metadata = "Phase 3")
        assertEquals(noted, next.modelUnsafe().rounds[0].scores[1])
        assertEquals(setOf(GameEffect.SaveNote(1, noted)), next.effects())
        // The scores, and so the totals, stay the same
        assertEquals(model.playerTotals, next.modelUnsafe().playerTotals)
    }

    @Test
    fun updateNoteTypedBackBeforeTheSaveFinishesIsSaved() {
        // "a" is typed and deleted again before its save comes back, and the empty note still has to be saved
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0))
        val typed = GameModel.update(model, GameEvent.UpdateNote(1, 2, "a")).modelUnsafe()
        val next = GameModel.update(typed, GameEvent.UpdateNote(1, 2, ""))

        assertEquals(setOf(GameEffect.SaveNote(1, model.rounds[0].scores[1])), next.effects())
    }

    @Test
    fun updateNoteUnchangedOrForAGoneRoundIsIgnored() {
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0))

        listOf(GameEvent.UpdateNote(1, 2, ""), GameEvent.UpdateNote(42, 2, "Gone")).forEach { event ->
            val next = GameModel.update(model, event)
            assertFalse(next.hasModel())
            assertTrue(next.effects().isEmpty())
        }
    }

    @Test
    fun scoreSavedForARemovedPlayerIsIgnored() {
        // The player was taken out of the game before their score finished saving
        val model = loadGame(settings(), listOf(1.0, 2.0, 3.0))
        val score = Score(id = 999, player = bob, value = 20.0)
        val next = GameModel.update(model, GameEvent.ScoreSaved(roundId = 1, score = score))

        assertFalse(next.hasModel())
        assertTrue(next.effects().isEmpty())
    }
}
