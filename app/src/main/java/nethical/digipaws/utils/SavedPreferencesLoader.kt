package nethical.digipaws.utils

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import nethical.digipaws.blockers.FocusModeBlocker
import nethical.digipaws.services.UsageTrackingService.AttentionSpanVideoItem
import nethical.digipaws.ui.activity.AppUsageConfig
import nethical.digipaws.ui.activity.MainActivity
import nethical.digipaws.ui.activity.TimedActionActivity

class SavedPreferencesLoader(private val context: Context) {

    private fun prefs(name: String): SharedPreferences =
        context.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun saveJson(file: String, key: String, value: Any) {
        prefs(file).edit().putString(key, Gson().toJson(value)).apply()
    }

    private inline fun <reified T> loadJson(file: String, key: String): T? {
        val json = prefs(file).getString(key, null)
        if (json.isNullOrEmpty()) return null
        return Gson().fromJson<T>(json, object : TypeToken<T>() {}.type)
    }

    private fun loadSet(file: String, key: String): Set<String> =
        prefs(file).getStringSet(key, emptySet()) ?: emptySet()

    private fun saveSet(file: String, key: String, value: Set<String>) {
        prefs(file).edit().putStringSet(key, value).apply()
    }

    // --- Apps and keywords ---
    fun loadPinnedApps(): Set<String> = loadSet("app_preferences", "pinned_apps")

    fun savePinned(pinnedApps: Set<String>) =
        saveSet("app_preferences", "pinned_apps", pinnedApps)

    fun loadIgnoredAppUsageTracker(): Set<String> = loadSet("app_usage_tracker", "ignored_apps")

    fun saveIgnoredAppUsageTracker(ignoredApps: Set<String>) =
        saveSet("app_usage_tracker", "ignored_apps", ignoredApps)

    fun loadBlockedKeywords(): Set<String> = loadSet("app_preferences", "blocked_keywords")

    fun saveBlockedKeywords(pinnedApps: Set<String>) =
        saveSet("app_preferences", "blocked_keywords", pinnedApps)

    fun loadBlockedApps(): HashMap<String, AppUsageConfig> {
        val type = object : TypeToken<HashMap<String, AppUsageConfig>>() {}.type
        return Gson().fromJson(loadBlockedAppsRaw(), type)
    }

    fun loadBlockedAppsRaw(): String {
        val sharedPreferences = prefs("app_preferences")

        // Migration from older versions
        if (sharedPreferences.contains("blocked_apps")) {
            val oldApps = sharedPreferences.getStringSet("blocked_apps", emptySet())
            val newList = mutableMapOf<String, AppUsageConfig>()
            oldApps?.forEach { newList[it] = AppUsageConfig(true, 0) }

            val json = Gson().toJson(newList)
            saveBlockedApps(json)
            sharedPreferences.edit().remove("blocked_apps").apply()
            return json
        }
        return sharedPreferences.getString("blocked_apps_with_time", "{}") ?: "{}"
    }

    fun saveBlockedApps(usageConfigs: String) {
        prefs("app_preferences").edit().putString("blocked_apps_with_time", usageConfigs).apply()
    }

    // --- Cheat hours and auto focus ---
    fun saveAppBlockerCheatHoursList(cheatHoursList: MutableList<TimedActionActivity.AutoTimedActionItem>) =
        saveJson("cheat_hours", "cheatHoursList", cheatHoursList)

    fun loadAppBlockerCheatHoursList(): MutableList<TimedActionActivity.AutoTimedActionItem> =
        loadJson("cheat_hours", "cheatHoursList") ?: mutableListOf()

    fun saveAutoFocusHoursList(cheatHoursList: MutableList<TimedActionActivity.AutoTimedActionItem>) =
        saveJson("auto_focus_hours", "auto_focus_list", cheatHoursList)

    fun loadAutoFocusHoursList(): MutableList<TimedActionActivity.AutoTimedActionItem> =
        loadJson("auto_focus_hours", "auto_focus_list") ?: mutableListOf()

    fun saveCheatHoursForViewBlocker(startTime: Int, endTime: Int) {
        prefs("cheat_hours").edit()
            .putInt("view_blocker_start_time", startTime)
            .putInt("view_blocker_end_time", endTime)
            .apply()
    }

    // --- Warning screens ---
    fun saveAppBlockerWarningInfo(warningData: MainActivity.WarningData) =
        saveJson("warning_data", "app_blocker", warningData)

    fun loadAppBlockerWarningInfo(): MainActivity.WarningData =
        loadJson("warning_data", "app_blocker") ?: MainActivity.WarningData()

    fun saveViewBlockerWarningInfo(warningData: MainActivity.WarningData) =
        saveJson("warning_data", "view_blocker", warningData)

    fun loadViewBlockerWarningInfo(): MainActivity.WarningData =
        loadJson("warning_data", "view_blocker") ?: MainActivity.WarningData()

    // --- Reel statistics ---
    fun saveUsageHoursAttentionSpanData(attentionSpanListData: MutableMap<String, MutableList<AttentionSpanVideoItem>>) =
        saveJson("attention_span_data", "attention_data", attentionSpanListData)

    fun loadUsageHoursAttentionSpanData(): MutableMap<String, MutableList<AttentionSpanVideoItem>> =
        loadJson("attention_span_data", "attention_data") ?: mutableMapOf()

    fun saveReelsScrolled(reelsData: MutableMap<String, Int>) =
        saveJson("attention_span_data", "reels_data", reelsData)

    fun getReelsScrolled(): MutableMap<String, Int> =
        loadJson("attention_span_data", "reels_data") ?: mutableMapOf()

    // --- Focus mode ---
    fun saveFocusModeData(focusModeData: FocusModeBlocker.FocusModeData) =
        saveJson("focus_mode", "focus_mode", focusModeData)

    fun getFocusModeData(): FocusModeBlocker.FocusModeData =
        loadJson("focus_mode", "focus_mode") ?: FocusModeBlocker.FocusModeData()

    fun saveFocusModeSelectedApps(appList: List<String>) =
        saveJson("focus_mode", "selected_apps", appList)

    fun getFocusModeSelectedApps(): List<String> =
        loadJson("focus_mode", "selected_apps") ?: listOf()

    // --- Other app lists ---
    fun saveKeywordBlockerIgnoredApps(appList: List<String>) =
        saveJson("Keyword_blocker_ignored_apps", "selected_apps", appList)

    fun getKeywordBlockerIgnoredApps(): List<String> =
        loadJson("Keyword_blocker_ignored_apps", "selected_apps") ?: listOf()

    fun setOverlayApps(selectedApps: Set<String>) = saveSet("overlay_apps", "apps", selectedApps)

    fun getOverlayApps(): Set<String> = loadSet("overlay_apps", "apps")

    fun loadGrayScaleApps(): Set<String> = loadSet("grayscale", "apps")

    fun saveGrayScaleApps(apps: Set<String>) = saveSet("grayscale", "apps", apps)
}
