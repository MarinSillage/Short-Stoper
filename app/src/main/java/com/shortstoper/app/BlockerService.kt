package com.shortstoper.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.shortstoper.app.detection.AccessibilityTree
import com.shortstoper.app.detection.FacebookReelsDetector
import com.shortstoper.app.detection.InstagramReelsDetector
import com.shortstoper.app.detection.ShortFormDetector
import com.shortstoper.app.detection.SnapchatSpotlightDetector
import com.shortstoper.app.detection.TikTokDetector
import com.shortstoper.app.detection.YouTubeShortsDetector

/**
 * The app's single accessibility service. Observes window events, dispatches
 * them to the matching short-form detector for the three target packages, and
 * fires the system Back action with a per-package debounce to prevent loops.
 * Instagram's selected Home tab is automatically redirected to Direct messages.
 */
class BlockerService : AccessibilityService() {

    companion object {
        /**
         * Minimum interval between two Back actions for the same package. Kept
         * well under the old 2s: several Backs are usually needed to leave a
         * short-form screen (the first only dismisses an in-player panel), so a
         * short cooldown retries quickly and shortens the total escape time.
         */
        private const val BACK_COOLDOWN_MS = 450L

        /**
         * Consecutive block attempts after which we escalate from Back to Home.
         * A single Back often only closes an overlay, so we give it a couple of
         * tries; if the short-form screen is still detected afterwards, Home is
         * the guaranteed way out (radical, but only used as a last resort).
         */
        private const val ESCALATE_AFTER_ATTEMPTS = 3

        /** Logcat tag used by debug-only diagnostics. */
        private const val TAG = "ShortStoper"

        /** Delay of the extra permission check scheduled when the service unbinds. */
        private const val UNBIND_RECHECK_DELAY_MS = 3_000L

        /** Interval of the screen re-check while a watched app is in front. */
        private const val RECHECK_INTERVAL_MS = 1_000L

        /**
         * Shared-preferences file and key for the in-app protection master
         * switch. [MainActivity] writes the flag when the user flips the toggle;
         * this service reads it on every event so protection can be paused and
         * resumed directly without touching the system accessibility setting.
         */
        const val PREFS_NAME = "short_stoper_prefs"
        const val KEY_PROTECTION_ENABLED = "protection_enabled"

        fun isProtectionEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_PROTECTION_ENABLED, true)

        fun isAccessibilityServiceEnabled(context: Context): Boolean {
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val component = ComponentName(context, BlockerService::class.java)
            return enabledServices.split(':').any {
                ComponentName.unflattenFromString(it) == component
            }
        }

        fun syncForegroundService(context: Context, enabled: Boolean) {
            val serviceIntent = Intent(context, BlockerService::class.java)
            if (enabled && isAccessibilityServiceEnabled(context)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(serviceIntent)
                } else {
                    context.startService(serviceIntent)
                }
            } else {
                context.startService(serviceIntent)
            }
        }

        /** Foreground-service notification id (keeps the process alive on MIUI). */
        private const val NOTIFICATION_ID = 1

        /** Notification channel id for the persistent protection notification. */
        private const val NOTIFICATION_CHANNEL_ID = "protection"

        /** Minimum interval between two diagnostic dumps for the same package. */
        private const val DEBUG_LOG_INTERVAL_MS = 2000L

        /**
         * Minimum interval between two full detection passes for the same
         * package. `TYPE_WINDOW_CONTENT_CHANGED` can fire dozens of times a
         * second; without throttling, the main-thread tree walk can stall the
         * service and get it killed.
         */
        private const val EVENT_THROTTLE_MS = 250L

        private const val INSTAGRAM_PACKAGE = "com.instagram.android"

        /** Time a TikTok tab switch gets to land before the feed is re-checked. */
        private const val TIKTOK_SWITCH_SETTLE_MS = 1_500L

        /** After TikTok opens, how long to wait for its tab bar before pressing Back. */
        private const val TIKTOK_STARTUP_GRACE_MS = 3_000L

        /** TikTok ships under two package names depending on the region. */
        private val TIKTOK_PACKAGES = setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")

        /**
         * Accessible labels of TikTok's Messages / Inbox bottom tab. TikTok
         * obfuscates the tab ids, so the tab is found by its label instead.
         */
        private val TIKTOK_INBOX_LABELS = setOf(
            "messages", "inbox", "boîte de réception", "boite de réception",
            "mensajes", "nachrichten", "posteingang", "mensagens", "messaggi", "berichten"
        )
        private const val INSTAGRAM_HOME_TAB_ID = "com.instagram.android:id/feed_tab"
        private const val INSTAGRAM_MESSAGES_TAB_ID = "com.instagram.android:id/direct_tab"
        private val INSTAGRAM_OTHER_TAB_IDS = arrayOf(
            "com.instagram.android:id/search_tab",
            "com.instagram.android:id/clips_tab",
            "com.instagram.android:id/reels_tab",
            "com.instagram.android:id/create_tab",
            "com.instagram.android:id/creation_tab",
            "com.instagram.android:id/profile_tab",
            "com.instagram.android:id/shop_tab"
        )
        private const val INSTAGRAM_REDIRECT_RETRY_DELAY_MS = 600L
        private const val INSTAGRAM_REDIRECT_GESTURE_DELAY_MS = 1500L
        private const val INSTAGRAM_REDIRECT_MAX_NOT_READY = 5

        /** Text markers whose presence is counted (never the text itself). */
        private val DEBUG_MARKERS = arrayOf("shorts", "reel", "clips", "spotlight", "for you", "pour toi", "following", "inbox", "watch")
    }

    /**
     * Central package -> detector registry. Adding a new platform requires only
     * a new [ShortFormDetector] implementation plus one entry here; existing
     * detectors are untouched (extensibility contract).
     */
    private val detectors: Map<String, ShortFormDetector> = mapOf(
        "com.google.android.youtube" to YouTubeShortsDetector(),
        "com.instagram.android" to InstagramReelsDetector(),
        "com.snapchat.android" to SnapchatSpotlightDetector(),
        // TikTok ships under two package names depending on the region.
        "com.zhiliaoapp.musically" to TikTokDetector(),
        "com.ss.android.ugc.trill" to TikTokDetector(),
        "com.facebook.katana" to FacebookReelsDetector()
    )

    /** Last Back-action time per package (monotonic clock). */
    private val lastActionTimes = mutableMapOf<String, Long>()

    /** Consecutive block attempts per package while still on short-form. */
    private val consecutiveBlocks = mutableMapOf<String, Int>()

    /** Last diagnostic dump time per package (monotonic clock). */
    private val debugLogTimes = mutableMapOf<String, Long>()

    /** Last full detection pass time per package (monotonic clock). */
    private val lastProcessTimes = mutableMapOf<String, Long>()

    /** Last time TikTok was switched to its Messages tab (monotonic clock). */
    private var tiktokLastSwitch = 0L

    /** When TikTok last came to the foreground (monotonic clock). */
    private var tiktokForegroundSince = 0L
    private var lastForegroundPackage = ""

    private val recheckHandler = Handler(Looper.getMainLooper())
    private val recheckRunnable = Runnable { recheckActiveWindow() }

    private val instagramRedirectHandler = Handler(Looper.getMainLooper())
    private var instagramRedirectRunnable: Runnable? = null
    private var instagramRedirectNotReadyCount = 0
    private var instagramRedirectClickRounds = 0
    private var instagramRedirectLastGestureTime = 0L
    private var instagramRedirectLastLogKey = ""

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Belt and braces: a malformed node tree from a third-party app must
        // never be able to take down the service (the system would then show
        // "this service is not working").
        try {
            handleEvent(event)
        } catch (t: Throwable) {
            Log.w(TAG, "unhandled event failure", t)
        }
    }

    private fun handleEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val packageName = event.packageName?.toString() ?: return
        val detector = detectors[packageName] ?: return

        // Master switch: when the user turns protection OFF in the app, the
        // service stays connected but does nothing until it is turned back on.
        if (!isProtectionEnabled()) {
            if (packageName == INSTAGRAM_PACKAGE) {
                cancelInstagramRedirect()
            }
            return
        }

        val now = SystemClock.elapsedRealtime()

        // Throttle: skip redundant bursts of content-changed events for the
        // same package so the main thread is not saturated by tree walks.
        val lastProcess = lastProcessTimes[packageName]
        if (lastProcess != null && now - lastProcess < EVENT_THROTTLE_MS) return

        evaluate(packageName, detector, now)
    }

    /**
     * Periodic re-check while a watched app is in the foreground. A playing
     * video emits no accessibility events, so if the first event arrived
     * before the player was in the tree (Reels / Spotlight still loading), the
     * short-form screen would otherwise stay up until the user touched
     * something. Runs on the main thread, at most once per [RECHECK_INTERVAL_MS],
     * and stops by itself as soon as no watched app is in front.
     */
    private fun scheduleRecheck() {
        recheckHandler.removeCallbacks(recheckRunnable)
        recheckHandler.postDelayed(recheckRunnable, RECHECK_INTERVAL_MS)
    }

    private fun recheckActiveWindow() {
        try {
            if (!isProtectionEnabled()) return
            val root = rootInActiveWindow ?: return
            val packageName = try {
                root.packageName?.toString()
            } finally {
                recycleNodeSafely(root)
            }
            val detector = packageName?.let { detectors[it] }
            if (detector == null) {
                // Left the watched apps (launcher, another app): remember it so
                // the next TikTok launch gets its start-up grace period again.
                packageName?.let { noteForeground(it, SystemClock.elapsedRealtime()) }
                return
            }
            evaluate(packageName, detector, SystemClock.elapsedRealtime())
        } catch (t: Throwable) {
            Log.w(TAG, "periodic re-check failed", t)
        }
    }

    private fun evaluate(packageName: String, detector: ShortFormDetector, now: Long) {
        lastProcessTimes[packageName] = now
        scheduleRecheck()

        val root = rootInActiveWindow
        if (root == null) {
            if (packageName == INSTAGRAM_PACKAGE) {
                requestInstagramRedirect()
            }
            return
        }

        // Apps keep sending events from the background (e.g. YouTube while
        // Instagram is in front). Only judge the window of the app the event
        // came from: running one app's detector on another app's tree is
        // wasted work and could misread that tree.
        val windowPackage = try {
            root.packageName?.toString()
        } catch (_: Exception) {
            null
        }
        if (windowPackage != packageName) {
            recycleNodeSafely(root)
            return
        }
        noteForeground(packageName, now)

        // The detector is responsible for recycling root (guaranteed via
        // try/finally inside every detector).
        val isShortForm = try {
            detector.isShortFormScreen(root)
        } catch (t: Throwable) {
            false
        }

        try {
            act(packageName, isShortForm, now)
        } finally {
            // Diagnostics walk the whole tree, which is slow on Instagram:
            // always log after acting so they never delay the block.
            if (BuildConfig.DEBUG) {
                logDebugDecision(packageName, isShortForm, now)
            }
        }
    }

    private fun act(packageName: String, isShortForm: Boolean, now: Long) {
        if (isShortForm) {
            if (packageName == INSTAGRAM_PACKAGE) {
                cancelInstagramRedirect()
            }
            // Timed cooldown (not a permanent lock): the first Back may only
            // dismiss an in-player panel (comments/likes), so we keep trying
            // every BACK_COOLDOWN_MS until the short-form screen actually exits.
            // TikTok: a tab switch takes a moment to land. Give it time instead
            // of counting the still-visible feed as a failed attempt.
            if (packageName in TIKTOK_PACKAGES && now - tiktokLastSwitch < TIKTOK_SWITCH_SETTLE_MS) return

            val last = lastActionTimes[packageName]
            if (last == null || now - last >= BACK_COOLDOWN_MS) {
                lastActionTimes[packageName] = now

                val attempts = (consecutiveBlocks[packageName] ?: 0) + 1
                consecutiveBlocks[packageName] = attempts

                // Escalate to Home after several Backs failed to leave the
                // short-form screen. Home exits the whole app, but guarantees
                // the user is no longer stuck in the short-form player.
                if (attempts >= ESCALATE_AFTER_ATTEMPTS) {
                    consecutiveBlocks[packageName] = 0
                    val ok = performGlobalAction(GLOBAL_ACTION_HOME)
                    if (BuildConfig.DEBUG) {
                        Log.d(TAG, "pkg=$packageName HOME fired ok=$ok (escalated after $attempts attempts)")
                    }
                } else if (packageName in TIKTOK_PACKAGES && openTikTokInbox(useGesture = attempts > 1)) {
                    // TikTok opens straight on the video feed, so Back would
                    // close the whole app. Switch to the Messages tab instead,
                    // which keeps chats usable while the feed stays out of reach.
                    tiktokLastSwitch = now
                    consecutiveBlocks[packageName] = 0
                    if (BuildConfig.DEBUG) {
                        Log.d(TAG, "pkg=$packageName switched to Messages tab (attempt $attempts)")
                    }
                } else if (packageName in TIKTOK_PACKAGES && attempts == 1 && isTikTokStarting(now)) {
                    // TikTok was just opened and its bottom bar is not drawn
                    // yet: wait for it rather than pressing Back, which would
                    // close the app instead of opening Messages.
                    consecutiveBlocks[packageName] = 0
                    if (BuildConfig.DEBUG) {
                        Log.d(TAG, "pkg=$packageName waiting for the tab bar")
                    }
                } else {
                    val ok = performGlobalAction(GLOBAL_ACTION_BACK)
                    if (BuildConfig.DEBUG) {
                        Log.d(TAG, "pkg=$packageName BACK fired ok=$ok (attempt $attempts)")
                    }
                }
            }
        } else {
            // Left short-form: reset the escalation counter.
            consecutiveBlocks[packageName] = 0
            if (packageName == INSTAGRAM_PACKAGE) {
                requestInstagramRedirect()
            }
        }
    }

    private fun requestInstagramRedirect() {
        if (instagramRedirectRunnable != null) return

        instagramRedirectClickRounds = 0
        instagramRedirectNotReadyCount = 0
        scheduleInstagramRedirectAttempt()
    }

    private fun scheduleInstagramRedirectAttempt() {
        if (instagramRedirectRunnable != null) return

        val attempt = Runnable {
            instagramRedirectRunnable = null
            performInstagramRedirectAttempt()
        }
        instagramRedirectRunnable = attempt
        instagramRedirectHandler.postDelayed(attempt, INSTAGRAM_REDIRECT_RETRY_DELAY_MS)
    }

    /**
     * Single redirect check. While Instagram stays on a Home-like screen this
     * reschedules itself, so the user cannot simply keep scrolling the Home
     * feed: navigation is retried until Messages is actually selected, the
     * user leaves Instagram, or a short-form screen takes over (the event
     * handler cancels this loop and fires Back instead).
     */
    private fun performInstagramRedirectAttempt() {
        if (!isProtectionEnabled() || !isAccessibilityServiceEnabled(this)) {
            cancelInstagramRedirect()
            return
        }

        val root = rootInActiveWindow
        if (root == null) {
            logInstagramRedirectState("no active window")
            instagramRedirectNotReadyCount++
            if (instagramRedirectNotReadyCount > INSTAGRAM_REDIRECT_MAX_NOT_READY) {
                cancelInstagramRedirect()
            } else {
                scheduleInstagramRedirectAttempt()
            }
            return
        }

        try {
            val activePackage = root.packageName?.toString()
            if (activePackage != INSTAGRAM_PACKAGE) {
                if (activePackage.isNullOrEmpty()) {
                    logInstagramRedirectState("window not ready")
                    instagramRedirectNotReadyCount++
                    if (instagramRedirectNotReadyCount > INSTAGRAM_REDIRECT_MAX_NOT_READY) {
                        cancelInstagramRedirect()
                    } else {
                        scheduleInstagramRedirectAttempt()
                    }
                } else {
                    cancelInstagramRedirect()
                }
                return
            }

            instagramRedirectNotReadyCount = 0

            // Already in Messages: nothing to do. This check also confirms
            // that a previous click/tap actually landed.
            if (isTabSelectedForId(root, INSTAGRAM_MESSAGES_TAB_ID)) {
                logInstagramRedirectState("messages selected")
                instagramRedirectClickRounds = 0
                return
            }

            // Another tab is active (Reels, Search, Profile, ...): leave the
            // user alone. The short-form blocker handles Reels separately.
            if (hasOtherInstagramTabSelected(root)) {
                logInstagramRedirectState("another tab selected")
                cancelInstagramRedirect()
                return
            }

            val homeSelected = isTabSelectedForId(root, INSTAGRAM_HOME_TAB_ID)
            val homeVisible = isTabVisibleForId(root, INSTAGRAM_HOME_TAB_ID)
            val messagesVisible = isTabVisibleForId(root, INSTAGRAM_MESSAGES_TAB_ID)

            // Some Instagram versions never mark feed_tab as selected while the
            // Home feed is showing. When no other tab is selected and both Home
            // and Messages tabs are visible, the Home feed is effectively active.
            val homeLike = homeSelected || (homeVisible && messagesVisible)
            if (!homeLike) {
                logInstagramRedirectState("no navigation bar visible")
                instagramRedirectNotReadyCount++
                if (instagramRedirectNotReadyCount > INSTAGRAM_REDIRECT_MAX_NOT_READY) {
                    cancelInstagramRedirect()
                } else {
                    scheduleInstagramRedirectAttempt()
                }
                return
            }

            // Home confirmed: push the user to Messages. The first rounds use
            // ACTION_CLICK; if navigation does not follow, escalate to an
            // injected tap at the tab's screen coordinates, which Instagram
            // cannot swallow while the user is scrolling.
            instagramRedirectClickRounds++
            val clicked = clickInstagramMessagesTab(root)
            logInstagramRedirectState(
                if (clicked) "messages click sent (round $instagramRedirectClickRounds)"
                else "messages tab not clickable (round $instagramRedirectClickRounds)"
            )

            val now = SystemClock.elapsedRealtime()
            if (instagramRedirectClickRounds >= 2 &&
                now - instagramRedirectLastGestureTime >= INSTAGRAM_REDIRECT_GESTURE_DELAY_MS
            ) {
                instagramRedirectLastGestureTime = now
                val tapped = tapInstagramMessagesTab(root)
                logInstagramRedirectState(if (tapped) "messages tap sent" else "messages tap failed")
            }
            scheduleInstagramRedirectAttempt()
        } catch (t: Exception) {
            Log.w(TAG, "Instagram Home-to-Messages redirect failed", t)
            scheduleInstagramRedirectAttempt()
        } finally {
            recycleNodeSafely(root)
        }
    }

    private fun isTabSelected(node: AccessibilityNodeInfo): Boolean =
        try {
            node.isVisibleToUser && (node.isSelected || node.isChecked)
        } catch (_: Exception) {
            false
        }

    private fun isTabVisible(node: AccessibilityNodeInfo): Boolean =
        try {
            node.isVisibleToUser
        } catch (_: Exception) {
            false
        }

    private fun isTabSelectedForId(root: AccessibilityNodeInfo, viewId: String): Boolean {
        val tabs = root.findAccessibilityNodeInfosByViewId(viewId).orEmpty()
        return try {
            tabs.any(::isTabSelected)
        } finally {
            tabs.forEach(::recycleNodeSafely)
        }
    }

    private fun isTabVisibleForId(root: AccessibilityNodeInfo, viewId: String): Boolean {
        val tabs = root.findAccessibilityNodeInfosByViewId(viewId).orEmpty()
        return try {
            tabs.any(::isTabVisible)
        } finally {
            tabs.forEach(::recycleNodeSafely)
        }
    }

    private fun hasOtherInstagramTabSelected(root: AccessibilityNodeInfo): Boolean {
        for (viewId in INSTAGRAM_OTHER_TAB_IDS) {
            val tabs = root.findAccessibilityNodeInfosByViewId(viewId).orEmpty()
            try {
                if (tabs.any(::isTabSelected)) return true
            } finally {
                tabs.forEach(::recycleNodeSafely)
            }
        }
        return false
    }

    private fun clickInstagramMessagesTab(root: AccessibilityNodeInfo): Boolean {
        var clicked = false
        try {
            val tabs = root.findAccessibilityNodeInfosByViewId(INSTAGRAM_MESSAGES_TAB_ID).orEmpty()
            try {
                for (tab in tabs) {
                    if (clickNodeOrClickableParent(tab)) {
                        clicked = true
                        break
                    }
                }
            } finally {
                tabs.forEach(::recycleNodeSafely)
            }
        } catch (t: Exception) {
            Log.w(TAG, "Instagram Direct messages tab could not be clicked", t)
        }
        return clicked
    }

    /**
     * Injects a real touch tap at the center of the visible Messages tab. Used
     * as a fallback when ACTION_CLICK is accepted by the framework but ignored
     * by Instagram (e.g. while the user is actively scrolling the feed).
     */
    private fun tapInstagramMessagesTab(root: AccessibilityNodeInfo): Boolean {
        val tabs = root.findAccessibilityNodeInfosByViewId(INSTAGRAM_MESSAGES_TAB_ID).orEmpty()
        return try {
            val tab = tabs.firstOrNull(::isTabVisible) ?: return false
            val rect = Rect()
            val hasBounds = try {
                tab.getBoundsInScreen(rect)
                rect.width() > 0 && rect.height() > 0
            } catch (_: Exception) {
                false
            }
            if (!hasBounds) return false

            val path = Path().apply { moveTo(rect.exactCenterX(), rect.exactCenterY()) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
                .build()
            try {
                dispatchGesture(gesture, null, null)
            } catch (_: Exception) {
                false
            }
        } finally {
            tabs.forEach(::recycleNodeSafely)
        }
    }

    private fun logInstagramRedirectState(state: String) {
        if (!BuildConfig.DEBUG || state == instagramRedirectLastLogKey) return
        instagramRedirectLastLogKey = state
        Log.d(TAG, "Instagram redirect: $state")
    }

    private fun cancelInstagramRedirect() {
        instagramRedirectRunnable?.let(instagramRedirectHandler::removeCallbacks)
        instagramRedirectRunnable = null
        instagramRedirectNotReadyCount = 0
        instagramRedirectClickRounds = 0
        instagramRedirectLastLogKey = ""
    }

    private fun noteForeground(packageName: String, now: Long) {
        if (packageName == lastForegroundPackage) return
        lastForegroundPackage = packageName
        if (packageName in TIKTOK_PACKAGES) tiktokForegroundSince = now
    }

    /** True during the first seconds after TikTok came to the foreground. */
    private fun isTikTokStarting(now: Long): Boolean =
        now - tiktokForegroundSince < TIKTOK_STARTUP_GRACE_MS

    /**
     * Switches TikTok to its Messages tab. The tab is matched by its accessible
     * label and must sit in the bottom fifth of the window, which rules out a
     * chat title or any other "Messages" text elsewhere on screen. Returns
     * false when the bottom navigation is not visible (e.g. a video opened
     * from a chat), so the caller falls back to Back.
     */
    private fun openTikTokInbox(useGesture: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val height = AccessibilityTree.windowHeight(root)
        if (height <= 0) {
            recycleNodeSafely(root)
            return false
        }
        val target = Rect()
        val found = try {
            AccessibilityTree.anyMatch(root) { node ->
                val label = ((node.contentDescription ?: node.text)?.toString() ?: "").trim().lowercase()
                if (label !in TIKTOK_INBOX_LABELS || !node.isVisibleToUser) return@anyMatch false
                val r = Rect().also { node.getBoundsInScreen(it) }
                if (r.top < height * 0.8 || r.width() <= 0) return@anyMatch false
                target.set(r)
                true
            }
        } finally {
            recycleNodeSafely(root)
        }
        if (!found) return false

        if (!useGesture) {
            // Re-find the node to click it: anyMatch recycles what it visits.
            val again = rootInActiveWindow ?: return false
            var clicked = false
            try {
                AccessibilityTree.anyMatch(again) { node ->
                    val r = Rect().also { node.getBoundsInScreen(it) }
                    if (r == target) {
                        clicked = clickNodeOrClickableParent(node)
                        true
                    } else false
                }
            } finally {
                recycleNodeSafely(again)
            }
            if (clicked) return true
        }

        // Fallback (or second attempt): a real tap on the tab's center.
        val path = Path().apply { moveTo(target.exactCenterX(), target.exactCenterY()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return try {
            dispatchGesture(gesture, null, null)
        } catch (_: Exception) {
            false
        }
    }

    private fun clickNodeOrClickableParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var ownsCurrent = false
        try {
            repeat(8) {
                val candidate = current ?: return false
                val clicked = try {
                    candidate.isVisibleToUser &&
                        candidate.isClickable &&
                        candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                } catch (_: Exception) {
                    false
                }
                if (clicked) return true

                val parent = try {
                    candidate.parent
                } catch (_: Exception) {
                    null
                }
                if (ownsCurrent) recycleNodeSafely(candidate)
                current = parent
                ownsCurrent = parent != null
            }
            return false
        } finally {
            if (ownsCurrent) current?.let(::recycleNodeSafely)
        }
    }

    private fun recycleNodeSafely(node: AccessibilityNodeInfo) {
        try {
            node.recycle()
        } catch (_: Exception) {
        }
    }

    /**
     * Debug-only diagnostics for tuning detection on a real device. Enabled only
     * for debuggable builds (sideloaded debug APKs), rate-limited per package,
     * and limited to structural metadata: view ids, class names, and the *count*
     * of nodes whose text mentions each marker. No user-visible text or content
     * is ever logged.
     */
    private fun logDebugDecision(packageName: String, isShortForm: Boolean, now: Long) {
        val last = debugLogTimes[packageName]
        if (last != null && now - last < DEBUG_LOG_INTERVAL_MS) return
        debugLogTimes[packageName] = now

        val root = rootInActiveWindow ?: return
        try {
            val ids = linkedSetOf<String>()
            val classes = linkedSetOf<String>()
            val markerCounts = mutableMapOf<String, Int>()
            val selectedIds = linkedSetOf<String>()
            val selectedLabels = linkedSetOf<String>()
            val largeNodes = linkedSetOf<String>()
            val height = AccessibilityTree.windowHeight(root)
            val width = AccessibilityTree.windowWidth(root)
            collectMeta(root, ids, classes, markerCounts, selectedIds, 0)
            collectLayout(root, selectedLabels, largeNodes, height, width, 0)

            Log.d(
                TAG,
                "pkg=$packageName decision=${if (isShortForm) "BLOCK" else "ALLOW"} " +
                    "markers=$markerCounts ids=$ids"
            )
            Log.d(TAG, "pkg=$packageName selected=$selectedIds classes=$classes")
            Log.d(TAG, "pkg=$packageName selectedLabels=$selectedLabels large=$largeNodes")
        } finally {
            try {
                root.recycle()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Debug-only: labels of *selected* nodes (navigation tabs, e.g. "Reels")
     * and the id/class of near-fullscreen nodes. Used to tune detectors for
     * apps whose tree has few view ids (TikTok, Facebook). Labels are cut to
     * 40 characters; message or post text is never selected, so never logged.
     */
    private fun collectLayout(
        node: AccessibilityNodeInfo,
        selectedLabels: MutableSet<String>,
        largeNodes: MutableSet<String>,
        height: Int,
        width: Int,
        depth: Int
    ) {
        if (depth > 30 || largeNodes.size > 40 || selectedLabels.size > 20) return
        try {
            if (node.isSelected) {
                val label = (node.contentDescription ?: node.text)?.toString().orEmpty().take(40)
                selectedLabels.add("${node.viewIdResourceName.orEmpty().substringAfter(":id/")}|$label")
            }
            if (AccessibilityTree.isLarge(node, height, width)) {
                val r = android.graphics.Rect().also { node.getBoundsInScreen(it) }
                largeNodes.add(
                    "${node.viewIdResourceName.orEmpty().substringAfter(":id/")}" +
                        "|${node.className?.toString()?.substringAfterLast('.')}|${r.top}-${r.bottom}"
                )
            }
        } catch (_: Exception) {
            return
        }
        val childCount = try { node.childCount } catch (_: Exception) { 0 }
        for (i in 0 until childCount) {
            val child = try { node.getChild(i) } catch (_: Exception) { null } ?: continue
            try {
                collectLayout(child, selectedLabels, largeNodes, height, width, depth + 1)
            } finally {
                recycleNodeSafely(child)
            }
        }
    }

    private fun collectMeta(
        node: AccessibilityNodeInfo,
        ids: MutableSet<String>,
        classes: MutableSet<String>,
        markerCounts: MutableMap<String, Int>,
        selectedIds: MutableSet<String>,
        depth: Int
    ) {
        if (depth > 25 || ids.size > 200 || classes.size > 300) return

        try {
            node.viewIdResourceName?.takeIf { it.isNotEmpty() }?.let { ids.add(it) }
            node.className?.toString()?.takeIf { it.isNotEmpty() }?.let { classes.add(it) }

            val id = node.viewIdResourceName.orEmpty()
            if (id.isNotEmpty() && node.isSelected) {
                selectedIds.add(id)
            }

            val text = node.text?.toString().orEmpty()
            val description = node.contentDescription?.toString().orEmpty()
            val combined = "$text $description"
            for (marker in DEBUG_MARKERS) {
                if (combined.contains(marker, ignoreCase = true)) {
                    markerCounts[marker] = markerCounts.getOrDefault(marker, 0) + 1
                }
            }
        } catch (_: Exception) {
            return
        }

        val childCount = try {
            node.childCount
        } catch (_: Exception) {
            0
        }
        for (i in 0 until childCount) {
            val child = try {
                node.getChild(i)
            } catch (_: Exception) {
                null
            } ?: continue
            try {
                collectMeta(child, ids, classes, markerCounts, selectedIds, depth + 1)
            } finally {
                try {
                    child.recycle()
                } catch (_: Exception) {
                }
            }
        }
    }

    /** Reads the in-app master switch (defaults to ON). */
    private fun isProtectionEnabled(): Boolean =
        BlockerService.isProtectionEnabled(this)

    override fun onInterrupt() {
        cancelInstagramRedirect()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        cancelInstagramRedirect()
        lastActionTimes.clear()
        consecutiveBlocks.clear()
        lastProcessTimes.clear()
        if (BuildConfig.DEBUG) {
            debugLogTimes.clear()
        }

        // Promote the service to a foreground service so aggressive OEM process
        // killers (MIUI/HyperOS "SwipeUpClean", EMUI, etc.) do not kill the
        // process and silently stop the accessibility service with it.
        if (isProtectionEnabled()) {
            promoteToForeground()
        }

        // Re-arm the background permission check (alarms are wiped when the
        // app is force-stopped) and clear a stale "accessibility disabled" alert.
        PermissionWatchdog.schedule(this)
        PermissionWatchdog.runCheck(this, force = false)

        if (BuildConfig.DEBUG) {
            Log.d(TAG, "service connected")
        }
    }

    /**
     * Called when Android disconnects the accessibility service: the user or
     * the system turned it off, so blocking has just stopped. Alert right away
     * instead of waiting for the next periodic check. The setting may not be
     * updated yet at this exact moment, and the process is often killed right
     * after, so a short alarm re-checks independently of this process.
     */
    override fun onUnbind(intent: Intent?): Boolean {
        // Being unbound means blocking has stopped. Alert now, without reading
        // the setting: Android often updates it only after this call, and on
        // EMUI the process is killed right after, before any alarm can fire.
        if (isProtectionEnabled()) {
            PermissionWatchdog.runCheck(this, force = true, assumeAccessibilityOff = true)
        }
        // Re-check shortly after with the real setting (clears a false alert,
        // e.g. when the service is only being restarted after an update).
        PermissionWatchdog.scheduleSoonCheck(this, UNBIND_RECHECK_DELAY_MS)
        return super.onUnbind(intent)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!isProtectionEnabled() || !isAccessibilityServiceEnabled(this)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        // START_STICKY lets the system retry the service after process reclaim.
        promoteToForeground()
        return START_STICKY
    }

    /**
     * Runs the service as a foreground service with a minimal, ongoing
     * notification. This is the most reliable defense against MIUI killing the
     * process when the app is swiped away from Recents or reclaimed in the
     * background. If Android rejects the typed foreground start, the service
     * retries with the legacy overload.
     */
    private fun promoteToForeground() {
        try {
            createNotificationChannel()
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
            } else {
                Notification.Builder(this)
            }
            val notification = builder
                .setSmallIcon(R.drawable.ic_stat_protect)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(R.string.notification_text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setPriority(Notification.PRIORITY_LOW)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                }
                try {
                    startForeground(NOTIFICATION_ID, notification, type)
                } catch (t: Throwable) {
                    Log.w(TAG, "typed startForeground failed, retrying without type", t)
                    startForeground(NOTIFICATION_ID, notification)
                }
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "could not promote to foreground service", t)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_text)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        cancelInstagramRedirect()
        recheckHandler.removeCallbacks(recheckRunnable)
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}