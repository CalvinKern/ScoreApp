package com.seakernel.android.scoreapp.game.classic

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.seakernel.android.scoreapp.R
import com.seakernel.android.scoreapp.calculator.CalculatorUtils
import com.seakernel.android.scoreapp.data.Round
import com.seakernel.android.scoreapp.databinding.HolderDeleteRoundRowBinding
import com.seakernel.android.scoreapp.databinding.HolderScoreRowDataBinding
import com.seakernel.android.scoreapp.ui.BaseViewHolder
import com.seakernel.android.scoreapp.utility.AnalyticsConstants
import com.seakernel.android.scoreapp.utility.ScoreFormat
import com.seakernel.android.scoreapp.utility.logEvent
import com.seakernel.android.scoreapp.utility.themeColor
import com.spotify.mobius.functions.Consumer

/**
 * The score table while deleting rounds: a row for each round, with a button that deletes it before its scores. The
 * scores can't be changed here and no rounds are added, so deleting is all that's left to do.
 *
 * A row is one item (instead of a cell for each score, like [GameScoreAdapter]), since a grid's columns are all the
 * same width and the delete button's column is narrower than a player's.
 */
class DeleteRoundsAdapter(
    private val hasDealer: Boolean,
    private val rounds: List<Round>,
    private val eventConsumer: Consumer<GameEvent>?,
) : RecyclerView.Adapter<DeleteRoundViewHolder>() {

    init {
        // The rows after a deleted round move up into its place, instead of every row changing
        setHasStableIds(true)
    }

    override fun getItemCount(): Int = rounds.size

    // The table's views are kept for reuse when it switches adapters, so this can't be a score cell's type
    override fun getItemViewType(position: Int): Int = VIEW_TYPE_DELETE_ROUND

    override fun getItemId(position: Int): Long = rounds[position].id ?: RecyclerView.NO_ID

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = DeleteRoundViewHolder(parent)

    override fun onBindViewHolder(holder: DeleteRoundViewHolder, position: Int) {
        holder.bind(hasDealer, rounds, position, eventConsumer)
    }

    private companion object {
        // After GameScoreAdapter's view types
        const val VIEW_TYPE_DELETE_ROUND = 100
    }
}

class DeleteRoundViewHolder(parent: ViewGroup) : BaseViewHolder<HolderDeleteRoundRowBinding>(
    HolderDeleteRoundRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
) {
    private val cells = mutableListOf<HolderScoreRowDataBinding>()

    init {
        // Screen readers stop on the delete button, then on the round's scores as one item (from its description)
        ViewCompat.setScreenReaderFocusable(binding.scoreCells, true)
    }

    /** @param index the round's position in [rounds], so its number is the one the table shows */
    fun bind(hasDealer: Boolean, rounds: List<Round>, index: Int, eventConsumer: Consumer<GameEvent>?) {
        val round = rounds[index]
        val roundNumber = index + 1
        val context = itemView.context
        showCells(round.scores.size)

        decorateRow(itemView, roundNumber)
        val isLastRound = index == rounds.lastIndex
        round.scores.forEachIndexed { i, score ->
            val cell = cells[i]
            val isDealer = hasDealer && score.player == round.dealer
            decorateCell(cell.root, cell.playerBorder, isDealer, isDealer && isLastRound, roundNumber)
            // The same as the score table, including what was typed when it couldn't be calculated
            val invalidInput = score.invalidInput()
            cell.playerScore.setText(
                invalidInput?.let { CalculatorUtils.toDisplayInput(it, context) } ?: ScoreFormat.format(score.value)
            )
            cell.playerScore.setTextColor(
                context.themeColor(if (invalidInput != null) R.attr.colorError else R.attr.colorOnSurface)
            )
        }

        binding.deleteRoundButton.contentDescription = context.getString(R.string.deleteRoundDescription, roundNumber)
        binding.scoreCells.contentDescription = context.getString(
            R.string.deleteRoundScoresDescription,
            roundNumber,
            round.scores.indices.joinToString(", ") { i ->
                context.getString(R.string.playerScoreDescription, round.scores[i].player.name, cells[i].playerScore.text)
            },
        )
        binding.deleteRoundButton.setOnClickListener {
            val roundId = round.id ?: return@setOnClickListener
            logEvent(AnalyticsConstants.Event.ROUND_DELETED)
            eventConsumer?.accept(GameEvent.DeleteRound(roundId))
        }
    }

    /** A cell for each score, reused as the rows are */
    private fun showCells(count: Int) {
        while (cells.size < count) {
            val cell = HolderScoreRowDataBinding.inflate(LayoutInflater.from(itemView.context), binding.scoreCells, false)
            cell.root.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            // Read-only, the same as a total (see ScoreViewHolder.bindTotal)
            cell.playerScore.isEnabled = false
            cell.playerScore.isFocusable = false
            cell.root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            binding.scoreCells.addView(cell.root)
            cells.add(cell)
        }
        while (cells.size > count) {
            binding.scoreCells.removeView(cells.removeAt(cells.lastIndex).root)
        }
    }
}
