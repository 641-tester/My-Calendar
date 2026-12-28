package me.proton.android.calendar.presentation.main

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.proton.android.calendar.BuildConfig
import me.proton.android.calendar.common.utils.CalendarFeatureFlag

object CalendarCustomHelper {

    private const val PREFS_NAME = "calendar_custom_prefs"
    private const val KEY_LOCK_ENABLED = "biometric_lock_enabled"
    private const val KEY_LOCK_TIMEOUT_MIN = "biometric_lock_timeout_min"
    private const val KEY_SCREEN_PRIVACY_ENABLED = "screen_privacy_flag_secure"
    private const val KEY_WIFI_ONLY_SYNC = "wifi_only_sync_enabled"
    private const val LOCK_OVERLAY_TAG = "custom_biometric_lock_overlay"

    @Volatile
    private var lastBackgroundedElapsedMs: Long = 0L

    @Volatile
    private var isUnlockedThisSession: Boolean = false

    @Volatile
    private var isPromptShowing: Boolean = false

    fun isLockEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_LOCK_ENABLED, false)

    fun setLockEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_LOCK_ENABLED, enabled).apply()
    }

    fun getLockTimeoutMinutes(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_LOCK_TIMEOUT_MIN, 0)

    fun setLockTimeoutMinutes(context: Context, minutes: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_LOCK_TIMEOUT_MIN, minutes).apply()
    }

    fun isScreenPrivacyEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SCREEN_PRIVACY_ENABLED, false)

    fun setScreenPrivacyEnabled(activity: AppCompatActivity, enabled: Boolean) {
        activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SCREEN_PRIVACY_ENABLED, enabled).apply()
        applyScreenPrivacy(activity)
    }

    fun applyScreenPrivacy(activity: AppCompatActivity) {
        val shouldSecure = isScreenPrivacyEnabled(activity) || isLockEnabled(activity)
        if (shouldSecure) {
            activity.window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.setRecentsScreenshotEnabled(false)
            }
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.setRecentsScreenshotEnabled(true)
            }
        }
    }

    fun isWifiOnlySyncEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_WIFI_ONLY_SYNC, false)

    fun setWifiOnlySyncEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_WIFI_ONLY_SYNC, enabled).apply()
    }

    fun isNetworkAllowed(context: Context): Boolean {
        if (!isWifiOnlySyncEnabled(context)) return true
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
    private fun showLockOverlay(activity: AppCompatActivity, onUnlockClick: () -> Unit) {
        val decorView = activity.window.decorView as? ViewGroup ?: return
        if (decorView.findViewWithTag<View>(LOCK_OVERLAY_TAG) != null) return

        val isDark = (activity.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES

        val bgColor = if (isDark) Color.parseColor("#141318") else Color.parseColor("#FFFFFF")
        val textColor = if (isDark) Color.WHITE else Color.parseColor("#1C1B1F")
        val subColor = if (isDark) Color.parseColor("#B0AEB8") else Color.parseColor("#5C5966")

        val container = LinearLayout(activity).apply {
            tag = LOCK_OVERLAY_TAG
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(bgColor)
            isClickable = true
            isFocusable = true
            elevation = 100f
            setPadding(64, 64, 64, 64)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val titleView = TextView(activity).apply {
            text = "Calendar Locked"
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            gravity = Gravity.CENTER
        }

        val subtitleView = TextView(activity).apply {
            text = "Verify your fingerprint, face, or PIN to view your schedule"
            setTextColor(subColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 48)
        }

        val unlockButton = Button(activity).apply {
            text = "Unlock"
            setOnClickListener { onUnlockClick() }
        }

        container.addView(titleView)
        container.addView(subtitleView)
        container.addView(unlockButton)
        decorView.addView(container)
    }

    private fun hideLockOverlay(activity: AppCompatActivity) {
        val decorView = activity.window.decorView as? ViewGroup ?: return
        decorView.findViewWithTag<View>(LOCK_OVERLAY_TAG)?.let { overlay ->
            decorView.removeView(overlay)
        }
    }


    fun onWindowFocusChanged(activity: AppCompatActivity, hasFocus: Boolean) {
        applyScreenPrivacy(activity)
        if (!isLockEnabled(activity)) {
            hideLockOverlay(activity)
            return
        }

        if (!hasFocus) {
            // Always show the opaque lock overlay immediately when focus leaves (Recents, Edge Panel, Notification shade)
            lastBackgroundedElapsedMs = SystemClock.elapsedRealtime()
            if (getLockTimeoutMinutes(activity) == 0) {
                isUnlockedThisSession = false
                showLockOverlay(activity) {
                    isPromptShowing = false
                    launchBiometricPrompt(activity)
                }
            }
        } else {
            // When focus returns, re-check lock state and prompt if still locked
            if (!isUnlockedThisSession) {
                isPromptShowing = false
                checkAndPromptBiometricLock(activity)
            }
        }
    }



    fun onAppBackgrounded(activity: AppCompatActivity) {
        lastBackgroundedElapsedMs = SystemClock.elapsedRealtime()
        isPromptShowing = false
        if (isLockEnabled(activity) && getLockTimeoutMinutes(activity) == 0) {
            forceLockNow(activity)
        }
    }

    fun forceLockNow(activity: AppCompatActivity) {
        if (!isLockEnabled(activity)) return
        isUnlockedThisSession = false
        isPromptShowing = false
        showLockOverlay(activity) {
            isPromptShowing = false
            launchBiometricPrompt(activity)
        }
    }

    fun checkAndPromptBiometricLock(activity: AppCompatActivity) {
        applyScreenPrivacy(activity)
        if (!isLockEnabled(activity)) {
            hideLockOverlay(activity)
            return
        }

        val timeoutMin = getLockTimeoutMinutes(activity)
        val elapsedMs = if (lastBackgroundedElapsedMs == 0L) Long.MAX_VALUE
        else SystemClock.elapsedRealtime() - lastBackgroundedElapsedMs

        if (isUnlockedThisSession && timeoutMin > 0 && elapsedMs < timeoutMin * 60_000L) {
            hideLockOverlay(activity)
            return
        }

        if (isUnlockedThisSession && lastBackgroundedElapsedMs == 0L) {
            hideLockOverlay(activity)
            return
        }

        isUnlockedThisSession = false
        showLockOverlay(activity) {
            isPromptShowing = false
            launchBiometricPrompt(activity)
        }

        if (!isPromptShowing) {
            launchBiometricPrompt(activity)
        }
    }
    private fun launchBiometricPrompt(activity: AppCompatActivity) {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL


        val canAuth = BiometricManager.from(activity).canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS)
    {
        hideLockOverlay(activity)
        Toast.makeText(activity, "Biometric/PIN not configured on device", Toast.LENGTH_SHORT)
            .show()
        return
    }

        isPromptShowing = true
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isPromptShowing = false
                    isUnlockedThisSession = true
                    lastBackgroundedElapsedMs = 0L
                    hideLockOverlay(activity)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    isPromptShowing = false
                    // Keep the lock overlay visible so content stays hidden if user cancels
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Calendar")
            .setSubtitle("Verify fingerprint, face, or device PIN")
            .setAllowedAuthenticators(authenticators)
            .build()

        prompt.authenticate(promptInfo)
    }

    fun showToolsAndDebugDialog(
        activity: AppCompatActivity,
        onOpenSearch: () -> Unit,
        onPickIcsFile: () -> Unit,
        extraDebugInfo: String
    ) {
        val lockStatus = if (isLockEnabled(activity)) {
            val min = getLockTimeoutMinutes(activity)
            if (min == 0) "ON (Immediate)" else "ON (${min}m timeout)"
        } else {
            "OFF"
        }
        val privacyStatus =
            if (isScreenPrivacyEnabled(activity)) "ON (Blocked)" else "OFF (Allowed)"
        val wifiStatus = if (isWifiOnlySyncEnabled(activity)) "Wi-Fi Only" else "Wi-Fi + Mobile"

        val options = arrayOf(
            "Search Events",
            "Import .ics Calendar File",
            "Biometric App Lock: $lockStatus",
            "Lock Timeout (0 / 1 / 5 / 15 / 60 min)",

            "Screen Privacy (FLAG_SECURE): $privacyStatus",
            "Network Sync Policy: $wifiStatus",
            "Advanced Debug & Diagnostics"
        )
        MaterialAlertDialogBuilder(activity)
            .setTitle("Custom Tools & Debug")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> onOpenSearch()
                    1 -> onPickIcsFile()
                    2 -> {
                        val next = !isLockEnabled(activity)
                        setLockEnabled(activity, next)
                        if (next) isUnlockedThisSession = true
                        Toast.makeText(
                            activity,
                            "Biometric App Lock: ${if (next) "Enabled" else "Disabled"}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }

                    3 -> {
                        val presets = listOf(0, 1, 5, 15, 60)
                        val cur = getLockTimeoutMinutes(activity)
                        val next = presets.firstOrNull { it > cur } ?: 0
                        setLockTimeoutMinutes(activity, next)
                        Toast.makeText(
                            activity,
                            "Lock timeout: ${if (next == 0) "Immediately" else "$next min"}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }

                    4 -> {
                        val next = !isScreenPrivacyEnabled(activity)
                        setScreenPrivacyEnabled(activity, next)
                        Toast.makeText(
                            activity,
                            "FLAG_SECURE: ${if (next) "Enabled (Screenshots blocked)" else "Disabled"}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }

                    5 -> {
                        val next = !isWifiOnlySyncEnabled(activity)
                        setWifiOnlySyncEnabled(activity, next)
                        Toast.makeText(
                            activity,
                            "Sync policy: ${if (next) "Wi-Fi Only" else "Wi-Fi + Mobile Data"}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }

                    6 -> showAdvancedDebugDialog(activity, extraDebugInfo)
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private const val GITHUB_RELEASES_API = "https://api." + "github.com/repos/641-tester/My-Calendar/releases/latest"







    private fun buildDebugReport(
        activity: AppCompatActivity,
        extraDebugInfo: String,
        updateSection: String
    ): String {
        val flagSecureActive =
            (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        val flagsSummary = CalendarFeatureFlag.entries.joinToString("\n") { flag ->
            "• ${flag.name}: fallback=${flag.fallbackValue} (local=${flag.isLocalFlag})"
        }

        return buildString {
            appendLine("=== APP UPDATE ===")
            appendLine(updateSection.trimEnd())
            appendLine()
            appendLine("=== APP & DEVICE ===")
            appendLine("Package: ${activity.packageName}")
            appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Build Type: ${BuildConfig.BUILD_TYPE} | Flavor: ${BuildConfig.FLAVOR}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})")
            appendLine()
            appendLine("=== SECURITY & NETWORK ===")
            appendLine(
                "Biometric Lock: ${isLockEnabled(activity)} (Timeout: ${
                    getLockTimeoutMinutes(
                        activity
                    )
                } min)"
            )
            appendLine("FLAG_SECURE (Pref): ${isScreenPrivacyEnabled(activity)} | Window Active: $flagSecureActive")
            appendLine(
                "Wi-Fi Only Sync: ${isWifiOnlySyncEnabled(activity)} | Network Allowed Now: ${
                    isNetworkAllowed(
                        activity
                    )
                }"
            )
            appendLine(extraDebugInfo)
            appendLine()
            appendLine("=== FEATURE FLAGS ===")
            appendLine(flagsSummary)
        }
    }

    private fun parseSemVer(tag: String): List<Int> =
        tag.removePrefix("v").removePrefix("V")
            .substringBefore("-")
            .substringBefore("+")
            .split(".")
            .map { it.toIntOrNull() ?: 0 }

    private fun isNewerVersion(currentTag: String, latestTag: String): Boolean {
        val cur = parseSemVer(currentTag)
        val lat = parseSemVer(latestTag)
        val maxLen = maxOf(cur.size, lat.size)
        for (i in 0 until maxLen) {
            val c = cur.getOrElse(i) { 0 }
            val l = lat.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    private fun classifyUpdateType(
        currentTag: String,
        latestTag: String,
        isPreRelease: Boolean
    ): String {
        if (isPreRelease) return "Pre-release / Beta"
        val cur = parseSemVer(currentTag)
        val lat = parseSemVer(latestTag)
        return when {
            lat.getOrElse(0) { 0 } > cur.getOrElse(0) { 0 } -> "Major Update"
            lat.getOrElse(1) { 0 } > cur.getOrElse(1) { 0 } -> "Minor Feature Update"
            lat.getOrElse(2) { 0 } > cur.getOrElse(2) { 0 } -> "Patch / Bugfix Update"
            else -> "Hotfix / Build Update"
        }
    }

    private fun showAdvancedDebugDialog(activity: AppCompatActivity, extraDebugInfo: String) {
        val currentVersionTag = "v${BuildConfig.VERSION_NAME}"
        val initialUpdateInfo = buildString {
            appendLine("Update Available=checking...")
            appendLine("Installed Version: $currentVersionTag (${BuildConfig.VERSION_CODE})")
            appendLine("Latest Version: checking...")
            appendLine("Update Type: checking...")
        }

        val scrollView = ScrollView(activity)
        val textView = TextView(activity).apply {
            text = buildDebugReport(activity, extraDebugInfo, initialUpdateInfo)
            textSize = 12f
            setPadding(48, 32, 48, 32)
            setTextIsSelectable(true)
        }
        scrollView.addView(textView)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("Advanced Debug View")
            .setView(scrollView)
            .setPositiveButton("OK", null)
            .show()

        Thread {
            val resolvedUpdateInfo = try {
                val conn = (URL(GITHUB_RELEASES_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"

                    setRequestProperty("User-Agent", "MyCalendar-Android")
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val rawTag = json.optString("tag_name", "").trim()
                    val latestTag =
                        if (rawTag.startsWith("v", ignoreCase = true)) rawTag else "v$rawTag"
                    val isPreRelease = json.optBoolean("prerelease", false)
                    val updateAvailable =
                        rawTag.isNotEmpty() && isNewerVersion(currentVersionTag, latestTag)
                    val updateType = if (updateAvailable) {
                        classifyUpdateType(currentVersionTag, latestTag, isPreRelease)
                    } else {
                        "None (Up to date)"
                    }
                    buildString {
                        appendLine("Update Available=$updateAvailable")
                        appendLine("Installed Version: $currentVersionTag (${BuildConfig.VERSION_CODE})")
                        appendLine("Latest Version: $latestTag")
                        appendLine("Update Type: $updateType")
                    }
                } else {
                    buildString {
                        appendLine("Update Available=false")
                        appendLine("Installed Version: $currentVersionTag (${BuildConfig.VERSION_CODE})")
                        appendLine("Latest Version: Unavailable (HTTP ${conn.responseCode})")
                        appendLine("Update Type: None")
                    }
                }
            } catch (e: Exception) {
                buildString {
                    appendLine("Update Available=false")
                    appendLine("Installed Version: $currentVersionTag (${BuildConfig.VERSION_CODE})")
                    appendLine("Latest Version: Offline / Unreachable")
                    appendLine("Update Type: None")
                }
            }

            activity.runOnUiThread {
                if (dialog.isShowing) {
                    textView.text = buildDebugReport(activity, extraDebugInfo, resolvedUpdateInfo)
                }
            }
        }.start()
    }
}


