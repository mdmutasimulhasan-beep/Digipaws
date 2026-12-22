package nethical.digipaws.services

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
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
        private const val KAHF_PACKAGE = "io.kahf.browser"
        private const val BROWSER_LIST_LIFETIME = 60_000L
        private const val BLOCK_DELAY = 1500
    }

    private var appBlockerWarning = MainActivity.WarningData()
    private lateinit var appBlocker: AppBlocker
    private val focusModeBlocker = FocusModeBlocker()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var notificationManager: NotificationTimerManager
    private var lastPackage = ""
    private var browserList: Set<String> = emptySet()
    private var browserListTime = 0L
    private var isReceiverRegistered = false

    override fun onCreate() {
        super.onCreate()
        appBlocker = AppBlocker(this)
        notificationManager = NotificationTimerManager(this)
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Block Alerts", NotificationManager.IMPORTANCE_HIGH
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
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

    private fun isUsbConnected(): Boolean {
        val status = applicationContext.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        return status?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) ==
                BatteryManager.BATTERY_PLUGGED_USB
    }

    private fun isAppABrowser(packageName: String): Boolean {
        if (packageName == KAHF_PACKAGE) return false

        val now = SystemClock.uptimeMillis()
        if (browserList.isEmpty() || now - browserListTime > BROWSER_LIST_LIFETIME) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
            browserList = packageManager
                .queryIntentActivities(intent, PackageManager.MATCH_ALL)
                .map { it.activityInfo.packageName }
                .toSet()
            browserListTime = now
        }
        return packageName in browserList
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return
        val className = event.className?.toString() ?: ""

        // --- PART 0: LOCKDOWN (Settings, Installer) ---
        if (packageName == "com.android.settings" || packageName.contains("packageinstaller")) {
            if (!isUsbConnected()) {
                val isCriticalAction = className.contains("DeviceAdminAdd") ||
                        className.contains("DateTimeSettings") ||
                        findTextInTree(rootInActiveWindow, "DigiPaws")

                if (isCriticalAction) {
                    performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                    showBlockNotification("Lockdown Active", "Modify settings via Laptop/USB only.")
                    return
                }
            }
        }

        if (packageName == this.packageName || packageName == "com.android.systemui") return

        // --- PART 1: BLOCK ALL BROWSERS EXCEPT KAHF ---
        if (isAppABrowser(packageName)) {
            if (isDelayOver(lastBackPressTimeStamp, BLOCK_DELAY)) {
                showBlockNotification("Strict Mode", "Browser blocked. Use Kahf Browser for safe access.")
                pressHome()
            }
            return
        }

        // --- PART 2: WEBSITE BLOCKING (inside Kahf) ---
        if (packageName == KAHF_PACKAGE) {
            val capturedUrl = findUrlInTree(rootInActiveWindow)
            if (capturedUrl != null) {
                if (capturedUrl.contains("google.com/search") && !capturedUrl.contains("safe=strict")) {
                    triggerWebsiteBlockAction("SafeSearch Guardian", "Enforcing Google SafeSearch...")
                    return
                }
                if (appBlocker.isWebSiteBlocked(capturedUrl)) {
                    triggerWebsiteBlockAction("Website Blocked", "Site: $capturedUrl")
                    return
                }
            }
        }

        // --- PART 3: APP BLOCKING / FOCUS MODE ---
        if (lastPackage != packageName) {
            lastPackage = packageName
            val focusModeResult = focusModeBlocker.doesAppNeedToBeBlocked(packageName)
            if (focusModeResult.isRequestingToUpdateSPData) {
                savedPreferencesLoader.saveFocusModeData(focusModeBlocker.focusModeData)
            }
            if (focusModeResult.isBlocked) {
                handleFocusModeBlockerResult()
                return
            }
            if (appBlocker.doesAppNeedToBeBlocked(packageName).isBlocked) {
                showBlockNotification("App Blocked", "$packageName is restricted.")
                triggerAppBlockAction(packageName)
            }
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
        if (node == null || !node.isVisibleToUser) return null

        val viewId = node.viewIdResourceName
        val isUrlField = viewId?.contains("url_bar") == true ||
                viewId?.contains("location") == true ||
                viewId?.contains("address") == true ||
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

    private fun handleFocusModeBlockerResult() {
        showBlockNotification("Focus Mode", "Focus session active.")
        returnToPreviousApp()
        lastPackage = ""
    }

    private fun triggerWebsiteBlockAction(title: String, message: String) {
        if (!isDelayOver(lastBackPressTimeStamp, BLOCK_DELAY)) return

        notificationManager.stopTimer()
        showBlockNotification(title, message)
        pressBack()
        showWarningScreen(message)
    }

    private fun triggerAppBlockAction(id: String) {
        notificationManager.stopTimer()
        lastPackage = ""
        returnToPreviousApp()
        showWarningScreen(id)
    }

    private fun showWarningScreen(id: String) {
        if (appBlockerWarning.isWarningDialogHidden) return

        handler.postDelayed({
            val dialogIntent = Intent(this, WarningActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra("mode", Constants.WARNING_SCREEN_MODE_APP_BLOCKER)
                putExtra("result_id", id)
            }
            startActivity(dialogIntent)
        }, 400)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        setupAppBlocker()
        setupFocusMode()

        val filter = IntentFilter().apply {
            addAction(INTENT_ACTION_REFRESH_FOCUS_MODE)
            addAction(INTENT_ACTION_REFRESH_APP_BLOCKER)
        }
        ContextCompat.registerReceiver(
            this, refreshReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isReceiverRegistered = true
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
        appBlocker.refreshUserBlockedApps()
        lastPackage = ""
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
        lastPackage = ""
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        if (isReceiverRegistered) unregisterReceiver(refreshReceiver)
    }
}