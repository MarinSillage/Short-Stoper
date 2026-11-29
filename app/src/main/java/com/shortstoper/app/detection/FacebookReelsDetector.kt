package com.shortstoper.app.detection

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Detects Facebook Reels: the Reels tab and the fullscreen Reels player
 * opened from anywhere (home feed shelf, a page, a share).
 *
 * Facebook strips nearly every view id ("(name removed)"), so detection uses
 * accessible labels verified on-device (French UI):
 *   - the Reels player is a near-fullscreen button labelled exactly "Reel"
 *     (the label is the product name, the same in every language);
 *   - the bottom tab reads "Reels, onglet 2 sur 5" when selected, so a
 *     selected node whose label starts with "Reels" means the Reels tab.
 * Neither signal appears on the home feed, notifications or the menu: Reels
 * thumbnails in the feed are small, so the size check keeps them allowed.
 */
class FacebookReelsDetector : ShortFormDetector {

    override fun isShortFormScreen(root: AccessibilityNodeInfo?): Boolean {
        if (root == null) return false
        try {
            val height = AccessibilityTree.windowHeight(root)
            val width = AccessibilityTree.windowWidth(root)
            return AccessibilityTree.anyMatch(root) { node ->
                val label = AccessibilityTree.description(node).trim()
                when {
                    label.equals("Reel", ignoreCase = true) ->
                        AccessibilityTree.isLarge(node, height, width)
                    label.startsWith("Reels", ignoreCase = true) ->
                        AccessibilityTree.isSelected(node) && AccessibilityTree.isVisible(node)
                    else -> false
                }
            }
        } catch (_: Exception) {
            return false
        } finally {
            try {
                root.recycle()
            } catch (_: Exception) {
            }
        }
    }
}
