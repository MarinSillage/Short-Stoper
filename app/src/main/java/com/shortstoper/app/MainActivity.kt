package com.shortstoper.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var toggle: Switch
    private lateinit var protectionStatus: TextView
    private lateinit var pager: PagerScrollView
    private lateinit var statsPage: StatsPage

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        keepClearOfSystemBars(findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0))

        toggle = findViewById(R.id.switch_blocker)
        toggle.isChecked = isProtectionEnabled()
        protectionStatus = findViewById(R.id.txt_protection_status)

        // Two pages: protection settings, then statistics (swipe left).
        pager = findViewById(R.id.pager)
        statsPage = StatsPage(this)
        pager.onPageChanged = { page ->
            updateDots(page)
            if (page == PAGE_STATS) statsPage.refresh()
        }
        findViewById<TextView>(R.id.btn_open_stats).setOnClickListener { pager.setPage(PAGE_STATS) }
        findViewById<TextView>(R.id.btn_back_to_protection).setOnClickListener {
            pager.setPage(PAGE_SETUP)
        }

        findViewById<Button>(R.id.btn_restricted_settings).setOnClickListener { openAppDetails() }
        findViewById<Button>(R.id.btn_accessibility).setOnClickListener {
            if (isConsentAccepted()) openAccessibilitySettings() else showAccessibilityConsent()
        }
        findViewById<Button>(R.id.btn_autostart).setOnClickListener {
            getSharedPreferences(BlockerService.PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_AUTOSTART_TAPPED, true).apply()
            openAutoStartSettings()
        }
        findViewById<Button>(R.id.btn_battery).setOnClickListener { openBatteryOptimizationSettings() }
        findViewById<Button>(R.id.btn_notifications).setOnClickListener { openNotificationSettings() }

        // Master switch: toggles blocking directly. BlockerService reads the
        // flag on every event, so no trip to the settings is needed.
        toggle.setOnCheckedChangeListener { _, checked ->
            setProtectionEnabled(checked)
            BlockerService.syncForegroundService(this, checked)
            refreshStatus()
        }

        maybePromptBatteryOptimization()
        requestNotificationPermissionIfNeeded()
        PermissionWatchdog.schedule(this)
    }

    override fun onResume() {
        super.onResume()
        toggle.isChecked = isProtectionEnabled()
        refreshStatus()
        refreshPermissionIndicators()
        // Clears the alert notification once every missing permission is fixed.
        PermissionWatchdog.runCheck(this, force = false)
        // Back from the usage-access screen: show the numbers right away.
        if (pager.currentPage == PAGE_STATS) statsPage.refresh()
    }

    private fun updateDots(page: Int) {
        findViewById<android.view.View>(R.id.dot_0).setBackgroundResource(
            if (page == PAGE_SETUP) R.drawable.dot_active else R.drawable.dot_inactive
        )
        findViewById<android.view.View>(R.id.dot_1).setBackgroundResource(
            if (page == PAGE_STATS) R.drawable.dot_active else R.drawable.dot_inactive
        )
    }

    /**
     * Shows a green tick on each permission button once the permission is
     * actually granted, so the user knows which step is done.
     */
    private fun refreshPermissionIndicators() {
        val accessibilityOn = isServiceEnabled()
        setTick(findViewById(R.id.btn_restricted_settings), accessibilityOn)
        setTick(findViewById(R.id.btn_accessibility), accessibilityOn)

        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        setTick(
            findViewById(R.id.btn_battery),
            powerManager.isIgnoringBatteryOptimizations(packageName)
        )

        setTick(
            findViewById(R.id.btn_notifications),
            getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        )

        // Auto-start state cannot be read through any public API, so the tick
        // reflects that the user has opened it (tapped the button) at least once.
        val autoStartTapped = getSharedPreferences(BlockerService.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTOSTART_TAPPED, false)
        setTick(findViewById(R.id.btn_autostart), autoStartTapped)
    }

    private fun setTick(button: Button, granted: Boolean) {
        val icon = if (granted) R.drawable.ic_check else 0
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, icon, 0)
    }

    private fun refreshStatus() {
        when {
            !isServiceEnabled() -> {
                protectionStatus.setText(R.string.status_accessibility_off)
                protectionStatus.setTextColor(getColor(R.color.text_muted))
            }
            isProtectionEnabled() -> {
                protectionStatus.setText(R.string.status_protected)
                protectionStatus.setTextColor(getColor(R.color.success))
            }
            else -> {
                protectionStatus.setText(R.string.status_not_protected)
                protectionStatus.setTextColor(getColor(R.color.text_muted))
            }
        }
    }

    private fun isProtectionEnabled(): Boolean = BlockerService.isProtectionEnabled(this)

    private fun setProtectionEnabled(enabled: Boolean) {
        getSharedPreferences(BlockerService.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(BlockerService.KEY_PROTECTION_ENABLED, enabled).apply()
    }

    private fun isServiceEnabled(): Boolean =
        BlockerService.isAccessibilityServiceEnabled(this)

    private fun openAccessibilitySettings() {
        // Go straight to Short Stoper's own service page instead of the generic
        // list where the user would have to tap "Downloaded apps" first.
        val component = ComponentName(this, BlockerService::class.java)
        val direct = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").apply {
            putExtra("android.provider.extra.ACCESSIBILITY_COMPONENT_NAME", component.flattenToString())
        }
        try {
            startActivity(direct)
            return
        } catch (_: Exception) {
            // Some devices do not support the direct page; fall back to the list.
        }
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: Exception) {
            openAppDetails()
        }
    }

    private fun openBatteryOptimizationSettings() {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                openAppDetails()
            }
        }
    }

    private fun openAutoStartSettings() {
        // The OEM "auto-start / app launch" screen, then app details as fallback.
        // On Huawei and Honor this is "App launch": the user must switch Short
        // Stoper to "Manage manually" and keep auto-launch, secondary launch and
        // run in background on, otherwise EMUI blocks the background permission
        // check while the app is closed.
        val candidates = listOf(
            Intent("miui.intent.action.OP_AUTO_START"),
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.optimize.process.ProtectActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.hihonor.systemmanager",
                    "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.coloros.safecenter",
                    "com.coloros.safecenter.permission.startup.StartupAppListActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.vivo.permissionmanager",
                    "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
                )
            )
        )
        for (intent in candidates) {
            try {
                startActivity(intent)
                return
            } catch (_: Exception) {
                // Try the next candidate.
            }
        }
        openAppDetails()
    }

    private fun openNotificationSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            openAppDetails()
        }
    }

    private fun openAppDetails() {
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            )
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: Exception) {
                // No settings screen available.
            }
        }
    }

    private fun isConsentAccepted(): Boolean =
        getSharedPreferences(BlockerService.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CONSENT_ACCEPTED, false)

    private fun setConsentAccepted() {
        getSharedPreferences(BlockerService.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_CONSENT_ACCEPTED, true).apply()
    }

    /**
     * Displays the accessibility-service disclosure required by Play before the
     * user enables the service. The affirmative action stays disabled until the
     * checkbox is ticked, and "Later" lets the user decline without enabling.
     */
    private fun showAccessibilityConsent() {
        val density = resources.displayMetrics.density

        val body = TextView(this).apply {
            text = getString(R.string.consent_body)
            textSize = 14f
            setTextColor(getColor(R.color.text_primary))
            setLineSpacing(2f * density, 1f)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(body)
        }
        val checkbox = CheckBox(this).apply {
            text = getString(R.string.consent_checkbox)
            setTextColor(getColor(R.color.text_primary))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * density).toInt()
            setPadding(pad, (4 * density).toInt(), pad, 0)
            addView(scroll, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (220 * density).toInt()
            ))
            addView(checkbox, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (16 * density).toInt() })
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.consent_title)
            .setView(container)
            .setPositiveButton(R.string.consent_accept) { _, _ ->
                setConsentAccepted()
                openAccessibilitySettings()
            }
            .setNegativeButton(R.string.consent_later) { d, _ -> d.dismiss() }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
            checkbox.setOnCheckedChangeListener { _, checked ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = checked
            }
        }
        dialog.show()
    }

    private fun maybePromptBatteryOptimization() {
        val prefs = getSharedPreferences(BlockerService.PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_BATTERY_PROMPT_SHOWN, false)) return
        prefs.edit().putBoolean(KEY_BATTERY_PROMPT_SHOWN, true).apply()

        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (powerManager.isIgnoringBatteryOptimizations(packageName)) return

        openBatteryOptimizationSettings()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_PERMISSION_REQUEST)
    }

    /**
     * Android 15+ draws apps edge to edge: without this the Stats and
     * Protection links sit under the status bar and the page dots under
     * the gesture bar.
     */
    private fun keepClearOfSystemBars(root: View) {
        // Before Android 15 the window already stops at the system bars.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            view.setPadding(view.paddingLeft, bars.top, view.paddingRight, bars.bottom)
            insets
        }
        root.requestApplyInsets()
    }

    companion object {
        private const val PAGE_SETUP = 0
        private const val PAGE_STATS = 1
        private const val KEY_BATTERY_PROMPT_SHOWN = "battery_prompt_shown"
        private const val KEY_AUTOSTART_TAPPED = "autostart_tapped"
        private const val KEY_CONSENT_ACCEPTED = "consent_accepted"
        private const val NOTIFICATION_PERMISSION_REQUEST = 1001
    }
}