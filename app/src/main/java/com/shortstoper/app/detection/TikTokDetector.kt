package com.shortstoper.app.detection

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Detects TikTok's video player: the For You / Following feeds, the Friends
 * feed, and any video opened full screen (from a profile, search, or a chat).
 *
 * TikTok obfuscates almost every view id and renames them on each release
 * (`ose`, `osf`, `l93`…), but the video item keeps a real, stable id:
 * `long_press_layout` (verified on-device, French UI). It is only present,
 * and near-fullscreen, while a video is actually playing — never on the
 * Messages inbox or the profile grid, which therefore stay usable.
 *
 * TikTok ships under two package names depending on the region, so the id is
 * looked up with the package of the window being inspected.
 */
class TikTokDetector : ShortFormDetector {

    override fun isShortFormScreen(root: AccessibilityNodeInfo?): Boolean {
        if (root == null) return false
        try {
            val pkg = root.packageName?.toString() ?: return false
            val height = AccessibilityTree.windowHeight(root)
            val width = AccessibilityTree.windowWidth(root)
            val players = try {
                root.findAccessibilityNodeInfosByViewId("$pkg:id/long_press_layout").orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
            return try {
                players.any { AccessibilityTree.isLarge(it, height, width) }
            } finally {
                players.forEach { node ->
                    try {
                        node.recycle()
                    } catch (_: Exception) {
                    }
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
