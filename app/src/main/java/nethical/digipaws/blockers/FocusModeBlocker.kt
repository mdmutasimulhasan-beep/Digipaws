package nethical.digipaws.blockers

import android.util.Log
import nethical.digipaws.Constants
import nethical.digipaws.ui.activity.TimedActionActivity
import nethical.digipaws.utils.TimeTools
import java.util.Calendar

class FocusModeBlocker : BaseBlocker() {

    // package-name -> [(start-time, end-time), ...]
    private val autoFocusHours: MutableMap<String, MutableList<Pair<Int, Int>>> = mutableMapOf()

    var focusModeData = FocusModeData()

    /**
     * Check if an app needs to be blocked because of manual or auto focus mode
     */
    fun doesAppNeedToBeBlocked(packageName: String): FocusModeResult {
        var hasFocusModeEnded = false

        // Manual focus mode
        if (focusModeData.isTurnedOn) {
            if (focusModeData.endTime < System.currentTimeMillis()) {
                focusModeData.isTurnedOn = false
                hasFocusModeEnded = true
            } else {
                val isSelected = focusModeData.selectedApps.contains(packageName)
                val shouldBlock = when (focusModeData.modeType) {
                    Constants.FOCUS_MODE_BLOCK_SELECTED -> isSelected
                    Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED -> !isSelected
                    else -> false
                }
                if (shouldBlock) {
                    return FocusModeResult(isBlocked = true, focusModeEndTime = focusModeData.endTime)
                }
            }
        }

        // Auto focus hours (still checked after manual focus mode has ended)
        val autoFocusEndTime = getEndTimeInMillis(packageName)
        return FocusModeResult(
            isBlocked = autoFocusEndTime != null,
            focusModeEndTime = autoFocusEndTime ?: -1,
            isRequestingToUpdateSPData = hasFocusModeEnded
        )
    }

    /**
     * Returns null if the app is not in auto focus hours,
     * otherwise the time (System.currentTimeMillis) when those hours end
     */
    private fun getEndTimeInMillis(packageName: String): Long? {
        val timeRanges = autoFocusHours[packageName] ?: return null

        val now = Calendar.getInstance()
        val currentMinutes = TimeTools.convertToMinutesFromMidnight(
            now.get(Calendar.HOUR_OF_DAY),
            now.get(Calendar.MINUTE)
        )

        for ((startMinutes, endMinutes) in timeRanges) {
            val isActive = if (startMinutes <= endMinutes) {
                currentMinutes >= startMinutes && currentMinutes < endMinutes
            } else {
                // The range passes midnight, for example 10 PM to 6 AM
                currentMinutes >= startMinutes || currentMinutes < endMinutes
            }

            if (isActive) {
                // Adding 1440 minutes (one day) handles ranges that pass midnight
                val remainingMinutes = (endMinutes - currentMinutes + 1440) % 1440
                return System.currentTimeMillis() + remainingMinutes * 60_000L
            }
        }
        return null
    }

    fun refreshCheatHoursData(focusData: List<TimedActionActivity.AutoTimedActionItem>) {
        autoFocusHours.clear()
        focusData.forEach { item ->
            item.packages.forEach { packageName ->
                autoFocusHours
                    .getOrPut(packageName) { mutableListOf() }
                    .add(Pair(item.startTimeInMins, item.endTimeInMins))
            }
        }
        Log.d("FocusModeBlocker", "Auto Focus Data updated $autoFocusHours")
    }

    /**
     * Manual focus mode information
     *
     * @property endTime when manual focus mode ends, -1 if not set
     * @property modeType [Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED] or [Constants.FOCUS_MODE_BLOCK_SELECTED]
     */
    data class FocusModeData(
        var isTurnedOn: Boolean = false,
        val endTime: Long = -1,
        val modeType: Int = Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED,
        var selectedApps: HashSet<String> = hashSetOf()
    )

    /**
     * @property focusModeEndTime when focus mode ends, -1 if not in focus mode
     * @property isRequestingToUpdateSPData true if focus mode has ended and must be saved
     */
    data class FocusModeResult(
        val isBlocked: Boolean,
        val focusModeEndTime: Long = -1,
        val isRequestingToUpdateSPData: Boolean = false
    )
}
