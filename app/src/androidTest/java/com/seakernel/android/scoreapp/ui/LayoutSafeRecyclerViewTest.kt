package com.seakernel.android.scoreapp.ui

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A grid cell asking to be scrolled on screen right away while it's laid out, the way 1.7.0 crashed in
 * GridLayoutManager.layoutChunk on a Samsung Galaxy S26 Ultra.
 */
class LayoutSafeRecyclerViewTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext

    /**
     * Shows the test sets up the crash. If a RecyclerView update stops this crashing, LayoutSafeRecyclerView may no
     * longer be needed.
     */
    @Test
    fun recyclerViewCrashesWhenACellScrollsItWhileLaidOut() {
        val error = layOutWithCellScrollingMidLayout(RecyclerView(context))

        assertTrue("Expected a NullPointerException, got $error", error is NullPointerException)
        val crashedIn = error!!.stackTrace.first()
        assertEquals(GridLayoutManager::class.java.name, crashedIn.className)
        assertEquals("layoutChunk", crashedIn.methodName)
    }

    @Test
    fun layoutSafeRecyclerViewIgnoresTheScroll() {
        val recyclerView = LayoutSafeRecyclerView(context)

        assertNull(layOutWithCellScrollingMidLayout(recyclerView))
        // Still at the top, with the first row laid out
        assertEquals(0, recyclerView.computeVerticalScrollOffset())
        assertEquals(0, recyclerView.getChildAt(0).top)
    }

    /** Lays out a grid of cells, then lays it out again with the first cell scrolling it as it's laid out */
    private fun layOutWithCellScrollingMidLayout(recyclerView: RecyclerView): Throwable? {
        var error: Throwable? = null
        instrumentation.runOnMainSync {
            try {
                val cells = Cells()
                recyclerView.layoutManager = GridLayoutManager(context, SPAN_COUNT)
                recyclerView.adapter = cells
                layOut(recyclerView)

                cells.scrollWhenLaidOut = true
                recyclerView.getChildAt(0).requestLayout()
                layOut(recyclerView)
            } catch (e: Throwable) {
                error = e
            }
        }
        return error
    }

    private fun layOut(view: View) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, WIDTH, HEIGHT)
    }

    private class Cells : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        /** Whether the next cell laid out asks to be scrolled on screen */
        var scrollWhenLaidOut = false

        override fun getItemCount() = 100

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val cell = object : View(parent.context) {
                override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
                    super.onLayout(changed, left, top, right, bottom)
                    if (!scrollWhenLaidOut) return
                    scrollWhenLaidOut = false
                    // A part of the cell below the bottom of the grid, so it has to scroll down to show it
                    requestRectangleOnScreen(Rect(0, HEIGHT, width, HEIGHT + ROW_HEIGHT), true)
                }
            }
            cell.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ROW_HEIGHT)
            return object : RecyclerView.ViewHolder(cell) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}
    }

    private companion object {
        const val SPAN_COUNT = 2
        const val ROW_HEIGHT = 100
        const val WIDTH = 400
        const val HEIGHT = 3 * ROW_HEIGHT
    }
}
