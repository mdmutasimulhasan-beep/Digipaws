package nethical.digipaws.services

import android.annotation.SuppressLint
import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import nethical.digipaws.Constants
import nethical.digipaws.blockers.AppBlocker
import nethical.digipaws.blockers.FocusModeBlocker
import nethical.digipaws.ui.activity.MainActivity
import nethical.digipaws.ui.activity.WarningActivity
import nethical.digipaws.utils.NotificationTimerManager
import nethical.digipaws.utils.getCurrentKeyboardPackageName
import nethical.digipaws.utils.getDefaultLauncherPackageName

class AppBlockerService : BaseBlockingService() {

    companion object {
        const val INTENT_ACTION_REFRESH_APP_BLOCKER = "nethical.digipaws.refresh.appblocker"
        const val INTENT_ACTION_REFRESH_APP_BLOCKER_COOLDOWN = "nethical.digipaws.refresh.appblocker.cooldown"
        const val INTENT_ACTION_REFRESH_FOCUS_MODE = "nethical.digipaws.refresh.focus_mode"
        private const val CHANNEL_ID = "block_alerts"
        private const val LATEST_BLOCK_NOTIFICATION_ID = 1001

        // Kahf Browser Package Name
        private const val KAHF_PACKAGE = "io.kahf.browser"
    }

    private var appBlockerWarning = MainActivity.WarningData()
    private lateinit var appBlocker : AppBlocker
    private val focusModeBlocker = FocusModeBlocker()
    private val handler = Handler(Looper.getMainLooper())
    private var updateRunnable: Runnable? = null
    private lateinit var notificationManager: NotificationTimerManager
    private var lastPackage = ""

    override fun onCreate() {
        super.onCreate()
        appBlocker = AppBlocker(this)
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "Block Alerts"
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(CHANNEL_ID, name, importance)
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun showBlockNotification(title: String, message: String) {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(LATEST_BLOCK_NOTIFICATION_ID, builder.build())
    }

    private fun returnToPreviousApp() {
        performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
        handler.postDelayed({
            val success = performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            if (!success) performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        }, 300)
    }

    /**
     * Dynamically identifies if an app is a browser by checking
     * if it is registered to handle 'https' web links.
     */
    private fun isAppABrowser(packageName: String): Boolean {
        if (packageName == KAHF_PACKAGE) return false

        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
        val resolveInfos = packageManager.queryIntentActivities(
            intent,
            PackageManager.MATCH_ALL
        )

        for (info in resolveInfos) {
            if (info.activityInfo.packageName == packageName) return true
        }
        return false
    }

    override fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return
        val className = event.className?.toString() ?: ""

        // --- PART 0: LOCKDOWN (Settings, Installer, etc.) ---
        if (packageName == "com.android.settings" || packageName.contains("packageinstaller")) {
            val batteryStatus: Intent? = applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val isUsb = batteryStatus?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, -1) == android.os.BatteryManager.BATTERY_PLUGGED_USB

            if (!isUsb) {
                val rootNode = rootInActiveWindow
                val isCriticalAction = findTextInTree(rootNode, "DigiPaws") ||
                        className.contains("DeviceAdminAdd") ||
                        className.contains("DateTimeSettings")

                if (isCriticalAction) {
                    performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                    showBlockNotification("Lockdown Active", "Modify settings via Laptop/USB only.")
                    return
                }
            }
        }

        if (packageName == this.packageName || packageName == "com.android.systemui") return

        // --- PART 1: BROWSER CATEGORY BLOCKING (Block all except Kahf) ---
        if (isAppABrowser(packageName)) {
            showBlockNotification("Strict Mode", "Browser blocked. Use Kahf Browser for safe access.")
            performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            return
        }

        // --- PART 2: WEBSITE BLOCKING (Only runs inside Kahf) ---
        if (packageName == KAHF_PACKAGE) {
            val capturedUrl = findUrlInTree(rootInActiveWindow)
            if (capturedUrl != null) {
                // Enforce SafeSearch
                if (capturedUrl.contains("google.com/search") && !capturedUrl.contains("safe=strict")) {
                    triggerWebsiteBlockAction("SafeSearch Guardian", "Enforcing Google SafeSearch...")
                    return
                }
                // Custom Site Blocking
                if (appBlocker.isWebSiteBlocked(capturedUrl)) {
                    triggerWebsiteBlockAction("Website Blocked", "Site: $capturedUrl")
                    return
                }
            }
        }

        // --- PART 3: APP USAGE LIMITS / FOCUS MODE ---
        if (lastPackage != packageName) {
            lastPackage = packageName
            val focusModeResult = focusModeBlocker.doesAppNeedToBeBlocked(packageName)
            if (focusModeResult.isBlocked) {
                handleFocusModeBlockerResult(focusModeResult)
                return
            }
            handleAppBlockerResult(appBlocker.doesAppNeedToBeBlocked(packageName), packageName)
        }
    }

    private fun findTextInTree(node: AccessibilityNodeInfo?, targetText: String): Boolean {
        if (node == null) return false
        if (node.text?.toString()?.contains(targetText, ignoreCase = true) == true ||
            node.contentDescription?.toString()?.contains(targetText, ignoreCase = true) == true) {
            return true
        }
        for (i in 0 until node.childCount) {
            if (findTextInTree(node.getChild(i), targetText)) return true
        }
        return false
    }

    private fun findUrlInTree(node: AccessibilityNodeInfo?): String? {
        if (node == null) return null

        // Strict Mode: Ignore nodes not visible to user (Fixes ghost blocks)
        if (!node.isVisibleToUser) return null

        val isUrlField = node.viewIdResourceName?.contains("url_bar") == true ||
                node.viewIdResourceName?.contains("location") == true ||
                node.viewIdResourceName?.contains("address") == true ||
                node.className == "android.widget.EditText"

        if (isUrlField) {
            val text = node.text?.toString() ?: node.contentDescription?.toString()
            if (!text.isNullOrBlank() && text.contains(".")) return text
        }
        for (i in 0 until node.childCount) {
            val result = findUrlInTree(node.getChild(i))
            if (result != null) return result
        }
        return null
    }

    private fun handleAppBlockerResult(result: AppBlocker.AppBlockerResult, packageName: String) {
        if (result.isBlocked) {
            showBlockNotification("App Blocked", "$packageName is restricted.")
            triggerAppBlockAction(packageName)
        }
    }

    private fun handleFocusModeBlockerResult(result: FocusModeBlocker.FocusModeResult) {
        if (!result.isBlocked) return
        showBlockNotification("Focus Mode", "Focus session active.")
        returnToPreviousApp()
        lastPackage = ""
    }

    private fun triggerWebsiteBlockAction(title: String, message: String) {
        notificationManager.stopTimer()
        showBlockNotification(title, message)
        performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        handler.postDelayed({
            val dialogIntent = Intent(this, WarningActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra("mode", Constants.WARNING_SCREEN_MODE_APP_BLOCKER)
                putExtra("result_id", message)
            }
            startActivity(dialogIntent)
        }, 150)
    }

    private fun triggerAppBlockAction(id: String) {
        notificationManager.stopTimer()
        lastPackage = ""
        returnToPreviousApp()
        handler.postDelayed({
            val dialogIntent = Intent(this, WarningActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra("mode", Constants.WARNING_SCREEN_MODE_APP_BLOCKER)
                putExtra("result_id", id)
            }
            startActivity(dialogIntent)
        }, 150)
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onServiceConnected() {
        super.onServiceConnected()
        setupAppBlocker()
        setupFocusMode()
        notificationManager = NotificationTimerManager(this)
        val filter = IntentFilter().apply {
            addAction(INTENT_ACTION_REFRESH_FOCUS_MODE)
            addAction(INTENT_ACTION_REFRESH_APP_BLOCKER)
            addAction(INTENT_ACTION_REFRESH_APP_BLOCKER_COOLDOWN)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) registerReceiver(refreshReceiver, filter, Context.RECEIVER_EXPORTED)
        else registerReceiver(refreshReceiver, filter)
    }

    private val refreshReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                INTENT_ACTION_REFRESH_FOCUS_MODE -> setupFocusMode()
                INTENT_ACTION_REFRESH_APP_BLOCKER -> setupAppBlocker()
            }
        }
    }

    private fun setupAppBlocker() {
        appBlockerWarning = savedPreferencesLoader.loadAppBlockerWarningInfo()
    }

    private fun setupFocusMode() {
        focusModeBlocker.refreshCheatHoursData(savedPreferencesLoader.loadAutoFocusHoursList())
        val selectedApps = savedPreferencesLoader.getFocusModeSelectedApps().toHashSet()
        val data = savedPreferencesLoader.getFocusModeData()
        if (data.modeType == Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED) {
            selectedApps.add("com.android.systemui")
            getDefaultLauncherPackageName(packageManager)?.let { selectedApps.add(it) }
            getCurrentKeyboardPackageName(this)?.let { selectedApps.add(it) }
        }
        data.selectedApps = selectedApps
        focusModeBlocker.focusModeData = data
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(refreshReceiver)
        updateRunnable?.let { handler.removeCallbacks(it) }
    }
}