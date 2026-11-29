package com.shortstoper.app.detection

import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.shortstoper.app.BuildConfig

/**
 * Detects Instagram Reels and the Explore/Discovery tab.
 *
 * Instagram keeps every tab of its main ViewPager preloaded in the tree at all
 * times, so `clips_viewer_view_pager` / `clips_video_container` etc. are present
 * even while the user is on the home feed, Direct, or Search. Counting those ids
 * anywhere in the tree therefore produced false positives and closed the app on
 * screens that are not Reels.
 *
 * Signals, checked in order:
 *   - `search_tab` selected -> the Explore/Discovery tab is showing. That tab is
 *     a mixed grid that also contains Reels, which cannot be told apart from the
 *     images reliably, so we block the whole tab (simplest correct behaviour).
 *   - the Reels pager is actually on screen and near-fullscreen. This is the
 *     primary signal: recent Instagram versions often leave the bottom-nav
 *     selection stale (Home or Direct still reported as selected while Reels is
 *     showing), so the selected tab alone cannot be trusted.
 *   - `clips_tab` selected with a Reels-player node visible.
 *
 * All lookups go through [AccessibilityNodeInfo.findAccessibilityNodeInfosByViewId]
 * rather than a full tree walk. Instagram's home tree is huge (feed + every
 * preloaded tab), and a capped walk could stop before reaching the Reels pager,
 * which is how Reels slipped through on device.
 */
class InstagramReelsDetector : ShortFormDetector {

    private companion object {
        const val PKG = "com.instagram.android:id/"
        const val TAG = "ShortStoper"

        /**
         * Fullscreen Reels pager; checked for on-screen size. Only the pager is
         * used here: inner player ids may also back tall inline videos in the
         * home feed, which must stay allowed.
         */
        val viewerIds = listOf("clips_viewer_view_pager")

        /** Any of these visible while the Reels tab is selected means Reels. */
        val playerIds = listOf(
            "clips_viewer_view_pager",
            "clips_video_container",
            "clips_media_component",
            "clips_single_media_component",
            "clips_expanded_touch_view"
        )
    }

    override fun isShortFormScreen(root: AccessibilityNodeInfo?): Boolean {
        if (root == null) return false
        try {
            val height = AccessibilityTree.windowHeight(root)
            val width = AccessibilityTree.windowWidth(root)

            // Case 1: the Explore/Discovery tab is selected.
            if (anyNode(root, "search_tab") { AccessibilityTree.isSelected(it) }) return true

            // Case 2: a Reels pager is actually on screen and near-fullscreen,
            // whichever tab Instagram reports as selected. `isLarge` requires
            // visibility + on-screen bounds, so the off-screen preloaded viewer
            // (kept inflated on feed/Direct/Search) does not false-positive.
            for (id in viewerIds) {
                if (anyNode(root, id) { AccessibilityTree.isLarge(it, height, width) }) {
                    if (BuildConfig.DEBUG) Log.d(TAG, "instagram reels: large $id")
                    return true
                }
            }

            // Case 3: the Reels bottom-nav tab is selected and a player node is
            // visible.
            if (!anyNode(root, "clips_tab") { AccessibilityTree.isSelected(it) }) return false
            return playerIds.any { id -> anyNode(root, id) { AccessibilityTree.isVisible(it) } }
        } catch (_: Exception) {
            return false
        } finally {
            try {
                root.recycle()
            } catch (_: Exception) {
            }
        }
    }

    /** True when any node with the given Instagram view id matches [predicate]. */
    private fun anyNode(
        root: AccessibilityNodeInfo,
        shortId: String,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): Boolean {
        val nodes = try {
            root.findAccessibilityNodeInfosByViewId(PKG + shortId).orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        return try {
            nodes.any { node -> try { predicate(node) } catch (_: Exception) { false } }
        } finally {
            nodes.forEach { node ->
                try {
                    node.recycle()
                } catch (_: Exception) {
                }
            }
        }
    }
}
