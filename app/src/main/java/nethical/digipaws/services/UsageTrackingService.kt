package nethical.digipaws.services

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.core.content.ContextCompat
import nethical.digipaws.blockers.ViewBlocker
import nethical.digipaws.ui.overlay.UsageStatOverlayManager
import nethical.digipaws.utils.TimeTools
import java.util.concurrent.TimeUnit

class UsageTrackingService : BaseBlockingService() {

    private var screenOnTime: Long = 0
    private var accumulatedTime: Long = 0
    private var isScreenOn = false
    private val handler = Handler(Looper.getMainLooper())
    private var updateRunnable: Runnable? = null

    private val usageStatOverlayManager by lazy { UsageStatOverlayManager(this) }
    private var userYSwipeEventCounter: Long = 0

    private var attentionSpanDataList = mutableMapOf<String, MutableList<AttentionSpanVideoItem>>()
    private var lastVideoViewFoundTime: Long? = null
    private var reelCountData = mutableMapOf<String, Int>()

    private var isReelCountToBeDisplayed = true
    private var isTimeElapsedCounterOn = true

    private var displayOverlayApps = hashSetOf<String>() // show overlay only on these apps
    private var lastScrollTime: Long = 0
    private var lastScrollY: Float = 0f
    private var isScrollInProgress = false
    private var lastEventTimeStamp = 0L
    private var areReceiversRegistered = false

    companion object {
        const val INTENT_ACTION_REFRESH_USAGE_TRACKER = "nethical.digipaws.refresh.usage_tracker"
        const val VIDEO_TYPE_REEL = 1
        private const val UPDATE_INTERVAL = 1000L
        private const val TAG = "ScreenTimeTracking"
        private const val SCROLL_DEBOUNCE_TIME = 800L
        private const val MIN_SCROLL_DISTANCE = 100f

        // Different apps send a different number of scroll events per video
        private val MIN_SCROLL_THRESHOLD = mapOf(
            "com.ss.android.ugc.trill" to 1,
            "com.zhiliaoapp.musically" to 1,
            "com.ss.android.ugc.aweme" to 1,
            "com.google.android.youtube" to 2,
            "app.revanced.android.youtube" to 2,
            "com.facebook.katana" to 2,
            "com.instagram.android" to 2
        )

        private val SUPPORTED_TRACKING_APPS = MIN_SCROLL_THRESHOLD.keys
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!isTimeElapsedCounterOn) return
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> handleScreenOn()
                Intent.ACTION_SCREEN_OFF -> handleScreenOff()
            }
        }
    }

    private val refreshReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == INTENT_ACTION_REFRESH_USAGE_TRACKER) setupTracker()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPE_VIEW_SCROLLED or
                    AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = AccessibilityServiceInfo.DEFAULT or
                    AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        }

        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(
            this, screenReceiver, screenFilter, ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ContextCompat.registerReceiver(
            this,
            refreshReceiver,
            IntentFilter(INTENT_ACTION_REFRESH_USAGE_TRACKER),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        areReceiversRegistered = true

        attentionSpanDataList = savedPreferencesLoader.loadUsageHoursAttentionSpanData()
        reelCountData = savedPreferencesLoader.getReelsScrolled()
        setupTracker()

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(
                this,
                "Please provide 'Draw over other apps' permission to make this service work properly.",
                Toast.LENGTH_LONG
            ).show()

            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
            )
        }
    }

    private fun setupTracker() {
        val sp = getSharedPreferences("config_tracker", Context.MODE_PRIVATE)
        isReelCountToBeDisplayed = sp.getBoolean("is_reel_counter", true)
        isTimeElapsedCounterOn = sp.getBoolean("is_time_elapsed", false)

        displayOverlayApps = savedPreferencesLoader.getOverlayApps().toHashSet()
        if (isReelCountToBeDisplayed) displayOverlayApps.addAll(SUPPORTED_TRACKING_APPS)

        applyTimerVisibility()
        if (!isTimeElapsedCounterOn) {
            handleScreenOff()
        } else if ((getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive) {
            handleScreenOn()
        }
    }

    private fun applyTimerVisibility() {
        usageStatOverlayManager.binding?.timeElapsedTxt?.visibility =
            if (isTimeElapsedCounterOn) View.VISIBLE else View.GONE
    }

    private fun handleScreenOn() {
        updateAccumulatedTime()
        isScreenOn = true
        screenOnTime = System.currentTimeMillis()
        startTimeTracking()
        Log.d(TAG, "Screen ON - Continuing from: ${formatElapsedTime(accumulatedTime)}")
    }

    private fun handleScreenOff() {
        updateAccumulatedTime()
        isScreenOn = false
        stopTimeTracking()
        Log.d(TAG, "Screen OFF - Current accumulated: ${formatElapsedTime(accumulatedTime)}")
    }

    private fun startTimeTracking() {
        stopTimeTracking()
        val runnable = object : Runnable {
            override fun run() {
                if (!isScreenOn) return
                val totalTime = accumulatedTime + (System.currentTimeMillis() - screenOnTime)
                usageStatOverlayManager.binding?.timeElapsedTxt?.text = formatElapsedTime(totalTime)
                handler.postDelayed(this, UPDATE_INTERVAL)
            }
        }
        updateRunnable = runnable
        handler.post(runnable)
    }

    private fun stopTimeTracking() {
        updateRunnable?.let { handler.removeCallbacks(it) }
        updateRunnable = null
    }

    private fun updateAccumulatedTime() {
        if (isScreenOn) {
            accumulatedTime += System.currentTimeMillis() - screenOnTime
            screenOnTime = System.currentTimeMillis()
        }
    }

    private fun formatElapsedTime(milliseconds: Long): String {
        val hours = TimeUnit.MILLISECONDS.toHours(milliseconds)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(milliseconds) % 60
        val seconds = TimeUnit.MILLISECONDS.toSeconds(milliseconds) % 60
        return String.format("%02d:%02d:%02d", hours, minutes, seconds)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return

        if (packageName in displayOverlayApps) {
            if (Settings.canDrawOverlays(this)) {
                usageStatOverlayManager.startDisplaying()
                applyTimerVisibility()
            }
        } else if (usageStatOverlayManager.isOverlayVisible) {
            usageStatOverlayManager.removeOverlay()
        }

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> checkReelScreen(packageName)
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> checkScroll(event, packageName)
        }
    }

    private fun checkReelScreen(packageName: String) {
        if (!isDelayOver(lastEventTimeStamp, 2000)) return
        lastEventTimeStamp = SystemClock.uptimeMillis()

        if (packageName !in SUPPORTED_TRACKING_APPS) {
            hideReelTrackingView()
            return
        }
        // TikTok and Facebook have no view ID in the list
        if (packageName in ViewBlocker.TIKTOK_PACKAGE_NAMES || packageName == "com.facebook.katana") return

        // Hide the counter only if NONE of the reel views is open
        val isReelOpen = ViewBlocker.BLOCKED_VIEW_ID_LIST.any {
            ViewBlocker.findElementById(rootInActiveWindow, it) != null
        }
        if (!isReelOpen) hideReelTrackingView()
    }

    private fun checkScroll(event: AccessibilityEvent, packageName: String) {
        val currentTime = System.currentTimeMillis()
        val scrollY = event.scrollY.toFloat()

        val isNewScroll = !isScrollInProgress ||
                (currentTime - lastScrollTime > SCROLL_DEBOUNCE_TIME &&
                        Math.abs(scrollY - lastScrollY) > MIN_SCROLL_DISTANCE)
        if (!isNewScroll) return

        val source = event.source?.className?.toString()

        when {
            packageName in ViewBlocker.TIKTOK_PACKAGE_NAMES &&
                    source == "androidx.viewpager.widget.ViewPager" -> handleScrollEvent(packageName)

            packageName == "com.facebook.katana" &&
                    source == "androidx.recyclerview.widget.RecyclerView" -> {
                val nodes = rootInActiveWindow?.findAccessibilityNodeInfosByText(
                    "FbShortsComposerAttachmentComponentSpec_STICKER"
                )
                if (!nodes.isNullOrEmpty()) handleScrollEvent(packageName)
            }

            packageName == "com.instagram.android" &&
                    source == "androidx.viewpager.widget.ViewPager" -> {
                val reelView = ViewBlocker.findElementById(
                    rootInActiveWindow, "com.instagram.android:id/root_clips_layout"
                )
                if (reelView != null) handleScrollEvent(packageName) else hideReelTrackingView()
            }

            (packageName == "com.google.android.youtube" ||
                    packageName == "app.revanced.android.youtube") &&
                    source == "android.support.v7.widget.RecyclerView" -> {
                val reelView = ViewBlocker.findElementById(
                    rootInActiveWindow, "$packageName:id/reel_recycler"
                )
                val comments = ViewBlocker.findElementById(
                    rootInActiveWindow, "$packageName:id/engagement_panel_content"
                )
                if (reelView != null && comments == null) handleScrollEvent(packageName)
                else hideReelTrackingView()
            }
        }

        lastScrollY = scrollY
        lastScrollTime = currentTime
    }

    private fun hideReelTrackingView() {
        usageStatOverlayManager.binding?.reelCounter?.visibility = View.GONE
        lastVideoViewFoundTime = null
    }

    private fun trackAttentionSpan(type: Int = VIDEO_TYPE_REEL) {
        lastVideoViewFoundTime?.let {
            val elapsedTime = ((SystemClock.uptimeMillis() - it) / 1000f).coerceAtMost(150f)
            attentionSpanDataList
                .getOrPut(TimeTools.getCurrentDate()) { mutableListOf() }
                .add(AttentionSpanVideoItem(elapsedTime, TimeTools.getCurrentTime(), type))
            savedPreferencesLoader.saveUsageHoursAttentionSpanData(attentionSpanDataList)
        }
        lastVideoViewFoundTime = SystemClock.uptimeMillis()
    }

    private fun handleScrollEvent(packageName: String) {
        val threshold = MIN_SCROLL_THRESHOLD[packageName] ?: return
        if (++userYSwipeEventCounter <= threshold) return

        isScrollInProgress = true
        userYSwipeEventCounter = 0

        val date = TimeTools.getCurrentDate()
        val newCount = (reelCountData[date] ?: 0) + 1
        reelCountData[date] = newCount
        usageStatOverlayManager.reelsScrolledThisSession = newCount

        usageStatOverlayManager.binding?.reelCounter?.apply {
            visibility = if (isReelCountToBeDisplayed) View.VISIBLE else View.GONE
            text = newCount.toString()
        }

        trackAttentionSpan()
        savedPreferencesLoader.saveReelsScrolled(reelCountData)

        handler.postDelayed({ isScrollInProgress = false }, SCROLL_DEBOUNCE_TIME)
    }

    override fun onInterrupt() {
        stopTimeTracking()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (areReceiversRegistered) {
            unregisterReceiver(screenReceiver)
            unregisterReceiver(refreshReceiver)
        }
        handler.removeCallbacksAndMessages(null)
    }

    data class AttentionSpanVideoItem(
        val elapsedTime: Float,
        val time: String,
        val type: Int = VIDEO_TYPE_REEL
    )
}
