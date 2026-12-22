package nethical.digipaws.services

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.DisplayMetrics
import android.util.Log
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import nethical.digipaws.Constants
import nethical.digipaws.blockers.ViewBlocker
import nethical.digipaws.ui.activity.MainActivity
import nethical.digipaws.ui.activity.WarningActivity

class ViewBlockerService : BaseBlockingService() {

    companion object {
        const val INTENT_ACTION_REFRESH_VIEW_BLOCKER = "nethical.digipaws.refresh.viewblocker"
        const val INTENT_ACTION_REFRESH_VIEW_BLOCKER_COOLDOWN =
            "nethical.digipaws.refresh.viewblocker.cooldown"
    }

    private val viewBlocker = ViewBlocker()
    private var warningScreenConfig = MainActivity.WarningData()
    private var lastEventTimeStamp = 0L
    private var isReceiverRegistered = false

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!isDelayOver(lastEventTimeStamp, 2000)) return

        val packageName = event?.packageName?.toString() ?: return
        val rootNode: AccessibilityNodeInfo = rootInActiveWindow ?: return

        handleViewBlockerResult(viewBlocker.doesViewNeedToBeBlocked(rootNode, packageName))
        lastEventTimeStamp = SystemClock.uptimeMillis()
    }

    override fun onInterrupt() {
    }

    private fun handleViewBlockerResult(result: ViewBlocker.ViewBlockerResult?) {
        if (result == null || !result.isBlocked) return

        if (result.requestHomePressInstead) pressHome() else pressBack()

        if (warningScreenConfig.isWarningDialogHidden) return

        val dialogIntent = Intent(this, WarningActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra("mode", Constants.WARNING_SCREEN_MODE_VIEW_BLOCKER)
            putExtra("result_id", result.viewId)
            putExtra("is_press_home", result.requestHomePressInstead)
        }
        startActivity(dialogIntent)
    }

    private val refreshReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            when (intent.action) {
                INTENT_ACTION_REFRESH_VIEW_BLOCKER -> setupBlocker()

                INTENT_ACTION_REFRESH_VIEW_BLOCKER_COOLDOWN -> {
                    val interval =
                        intent.getIntExtra("selected_time", warningScreenConfig.timeInterval)
                    val viewId = intent.getStringExtra("result_id") ?: return
                    viewBlocker.applyCooldown(viewId, SystemClock.uptimeMillis() + interval)
                }
            }
        }
    }

    private fun setupBlocker() {
        warningScreenConfig = savedPreferencesLoader.loadViewBlockerWarningInfo()

        val cheatHours = getSharedPreferences("cheat_hours", Context.MODE_PRIVATE)
        viewBlocker.cheatMinuteStartTime = cheatHours.getInt("view_blocker_start_time", -1)
        viewBlocker.cheatMinutesEndTIme = cheatHours.getInt("view_blocker_end_time", -1)

        val reelData = getSharedPreferences("config_reels", Context.MODE_PRIVATE)
        viewBlocker.isIGInboxReelAllowed = reelData.getBoolean("is_reel_inbox", false)
        viewBlocker.isFirstReelInFeedAllowed = reelData.getBoolean("is_reel_first", false)
        Log.d("data", viewBlocker.isFirstReelInFeedAllowed.toString())
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        setupBlocker()

        serviceInfo = AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = AccessibilityServiceInfo.DEFAULT or
                    AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        }

        val displayMetrics: DisplayMetrics = resources.displayMetrics
        viewBlocker.screenHeight = displayMetrics.heightPixels
        viewBlocker.screenWidth = displayMetrics.widthPixels

        val filter = IntentFilter().apply {
            addAction(INTENT_ACTION_REFRESH_VIEW_BLOCKER)
            addAction(INTENT_ACTION_REFRESH_VIEW_BLOCKER_COOLDOWN)
        }
        ContextCompat.registerReceiver(
            this, refreshReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isReceiverRegistered = true
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isReceiverRegistered) unregisterReceiver(refreshReceiver)
    }
}