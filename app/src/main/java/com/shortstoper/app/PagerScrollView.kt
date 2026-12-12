package com.shortstoper.app

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.HorizontalScrollView

/**
 * A minimal swipeable pager built on HorizontalScrollView (no AndroidX needed).
 * Its single child is a horizontal LinearLayout whose children are the pages;
 * each page is sized to the screen width and the scroll always settles on a
 * whole page.
 */
class PagerScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : HorizontalScrollView(context, attrs) {

    /** Called with the new page index once a page change starts settling. */
    var onPageChanged: ((Int) -> Unit)? = null

    var currentPage = 0
        private set

    private var flung = false

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isFillViewport = true
    }

    private val pageCount: Int
        get() = (getChildAt(0) as? ViewGroup)?.childCount ?: 0

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val content = getChildAt(0) as? ViewGroup ?: return
        for (i in 0 until content.childCount) {
            val child = content.getChildAt(i)
            val params = child.layoutParams
            if (params.width != w) {
                params.width = w
                child.layoutParams = params
            }
        }
        post { scrollTo(currentPage * w, 0) }
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val handled = super.onTouchEvent(ev)
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (!flung) snapTo(nearestPage())
            flung = false
        }
        return handled
    }

    /** A quick swipe always moves one page in its direction. */
    override fun fling(velocityX: Int) {
        flung = true
        val w = width
        if (w <= 0) return
        val pageOnLeft = scrollX / w
        snapTo(if (velocityX > 0) pageOnLeft + 1 else pageOnLeft)
    }

    fun setPage(page: Int, smooth: Boolean = true) {
        if (smooth) {
            snapTo(page)
        } else {
            val p = page.coerceIn(0, maxOf(pageCount - 1, 0))
            scrollTo(p * width, 0)
            changePage(p)
        }
    }

    private fun nearestPage(): Int = if (width <= 0) 0 else (scrollX + width / 2) / width

    private fun snapTo(page: Int) {
        val p = page.coerceIn(0, maxOf(pageCount - 1, 0))
        smoothScrollTo(p * width, 0)
        changePage(p)
    }

    private fun changePage(page: Int) {
        if (page == currentPage) return
        currentPage = page
        onPageChanged?.invoke(page)
    }
}
