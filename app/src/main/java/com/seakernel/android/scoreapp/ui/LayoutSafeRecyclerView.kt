package com.seakernel.android.scoreapp.ui

import android.content.Context
import android.util.AttributeSet
import androidx.recyclerview.widget.RecyclerView

/**
 * A recycler view that ignores scrolls asked for in the middle of its own layout.
 *
 * Scrolling right away (e.g. a row calling requestRectangleOnScreen with immediate set while it's laid out) makes the
 * layout manager lay out more rows in the middle of laying out a row. A grid then loses track of that row's views
 * and crashes with a NullPointerException in GridLayoutManager.layoutChunk. This crashed 1.7.0 on a Samsung Galaxy
 * S26 Ultra, from a caller we never found.
 *
 * The scroll is dropped instead of done after the layout, since it was measured from rows that were still moving.
 * Scrolls asked for outside a layout (e.g. moving focus to a cell that's off screen) work as usual.
 */
class LayoutSafeRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : RecyclerView(context, attrs, defStyleAttr) {

    override fun scrollBy(x: Int, y: Int) {
        if (isComputingLayout) return
        super.scrollBy(x, y)
    }
}
