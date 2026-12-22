package nethical.digipaws.blockers

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import nethical.digipaws.utils.SavedPreferencesLoader
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Calendar

class AppBlocker(private val context: Context) : BaseBlocker() {

    private val fileBlockedWebsites = HashSet<String>()
    private var userBlockedApps: Set<String> = emptySet()

    // --- NIGHT LOCK CONFIG ---
    private val SLEEP_HOUR = 0 // 12:00 AM
    private val WAKE_HOUR = 6  // 06:00 AM

    private val browserPackages = setOf(
        "com.brave.browser", "com.android.chrome", "org.mozilla.firefox",
        "com.opera.browser", "com.microsoft.emmx", "com.duckduckgo.mobile.android",
        "com.sec.android.app.sbrowser"
    )

    // 1. KEYWORDS (matched as whole words)
    private val blockedKeywords = setOf(
        "nude", "nudes", "leaked", "fap", "hot-celebs",
        "breast", "breastfeding", "choti", "chodon", "magi", "viral", "ojachar", "cuckold", "cuck",
        "choda", "choda-chodi", "chudir", "khanki", "magir",
        "চটি", "চটিগল্প", "সেক্স", "চোদন", "চোদা", "চুদি", "খানকি", "মাগি", "বাল", "চুদিরভাই", "গুদ", "যৌন-মিলন",
        "অশ্লীল", "গোপন-ভিডিও", "ল্যাংটা", "নগ্ন", "পুটকি", "ভোদা", "গোয়া"
    )

    // Keywords that are blocked even inside a longer word
    private val partialKeywords = setOf("deepfake", "sextape", "celebleak")

    private val keywordRegex: Regex by lazy {
        val words = blockedKeywords.joinToString("|") { keyword ->
            keyword.split("-").joinToString("[-+_ ]+") { Regex.escape(it) }
        }
        Regex("(?<![\\p{L}\\p{M}\\p{N}])(?:$words)(?![\\p{L}\\p{M}\\p{N}])")
    }

    // 2. MANUAL WEBSITES (subdomains are blocked too)
    private val manualBlockedWebsites = setOf(
        "t.me", "telegram.org", "terabox.com", "facebook.com",
        "instagram.com", "tiktok.com", "twitter.com", "x.com", "netflix.com",
        "hotpic.cc", "celebmasta.com", "calebjihad.com", "mrdeepfakes.com",
        "deepfakesweb.com", "babeopedia.com", "socialgrep.com",
        "mlwbd.com", "mlwbd.info", "mlwbd.red",
        "movies4u.vip", "movies4u.com", "movies4u.co",
        "moviesflix.com", "moviesflix.in", "themoviesflix.co", "moviesflix.one",
        "dotmovies.com", "vegamovies.com", "katmoviehd.com",
        "youtube.com", "youtu.be", "googlevideo.com", "ytimg.com"
    )

    // 3. SPECIFIC APP BLOCKING
    private val hardcodedBlockedApps = setOf(
        "org.telegram.messenger", "org.thunderdog.challegram", "com.dubox.drive",
        "com.facebook.katana", "com.facebook.lite", "com.instagram.android",
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.twitter.android",
        "com.google.android.youtube", "com.netflix.mediaclient", "com.piah.hotapp",
        "com.piah.video", "com.chaturbate.android", "com.bongacams.android", "com.onlyfans.android",
        "com.vivid.entertainment", "com.pornhub.android", "com.xvideos.android", "com.tinder",
        "com.grindrapp.android", "com.badoo.mobile", "com.xnxx.android",
        "com.deepstatement.stashx", "com.blocking.sites", "org.xbmc.kodi",
        "com.bumble.app", "co.adultfnder.android", "org.hola.messenger",
        "com.videochat.livetalk", "com.tango.me",
        "sg.cocofun", "com.icocofun.us.maga", "com.uukasoft.cocofun",

        // --- INSTALLER SHIELD ---
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.coloros.safecenter",
        "com.realme.securitycheck",
        "com.heytap.appplatform"
    )

    init {
        loadBlocklistFromFile()
        refreshUserBlockedApps()
    }

    fun refreshUserBlockedApps() {
        userBlockedApps = try {
            SavedPreferencesLoader(context).loadBlockedApps().keys.toSet()
        } catch (e: Exception) {
            Log.e("DigiPaws", "Error loading blocked apps: ${e.message}")
            emptySet()
        }
    }

    private fun isNightLockActive(): Boolean {
        val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return currentHour >= SLEEP_HOUR && currentHour < WAKE_HOUR
    }

    private fun showBlockToast(message: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadBlocklistFromFile() {
        val fileNames = listOf("porn_sites.txt", "porn_hosts.txt")
        fileNames.forEach { fileName ->
            try {
                val reader = BufferedReader(InputStreamReader(context.assets.open(fileName)))
                reader.useLines { lines ->
                    lines.forEach { line ->
                        val trimmedLine = line.trim()
                        if (trimmedLine.isNotEmpty() && !trimmedLine.startsWith("#")) {
                            val parts = trimmedLine.split(Regex("\\s+"))
                            val domain = if (parts.size >= 2) parts[1] else parts[0]
                            val cleanDomain = domain.lowercase().removePrefix("www.")
                            if (cleanDomain != "localhost" && cleanDomain != "0.0.0.0" && cleanDomain != "127.0.0.1") {
                                fileBlockedWebsites.add(cleanDomain)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("DigiPaws", "Error loading $fileName: ${e.message}")
            }
        }
    }

    private fun getHost(url: String): String {
        return url.removePrefix("https://").removePrefix("http://")
            .substringBefore("/").substringBefore("?")
            .substringBefore("#").substringBefore(":")
            .removePrefix("www.")
            .trimEnd('.')
    }

    // --- WEBSITE CHECK LOGIC ---
    fun isWebSiteBlocked(urlText: String?): Boolean {
        if (isNightLockActive()) {
            showBlockToast("🌙 Night Lock: Browsing is disabled until 6 AM")
            return true
        }

        if (urlText.isNullOrBlank()) return false
        val cleanUrl = urlText.lowercase().trim()

        val decodedUrl = Uri.decode(cleanUrl)
        if (keywordRegex.containsMatchIn(decodedUrl)) return true
        if (partialKeywords.any { decodedUrl.contains(it) }) return true

        // Check the host and its parent domains: a.b.com, then b.com
        var domain = getHost(cleanUrl)
        while (domain.contains(".")) {
            if (domain in manualBlockedWebsites || domain in fileBlockedWebsites) return true
            domain = domain.substringAfter(".")
        }
        return false
    }

    // --- APP CHECK LOGIC ---
    fun doesAppNeedToBeBlocked(packageName: String): AppBlockerResult {
        val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME) }
        val resolveInfo = context.packageManager.resolveActivity(intent, 0)
        val currentLauncher = resolveInfo?.activityInfo?.packageName

        if (packageName == "com.android.settings" ||
            packageName == "com.android.systemui" ||
            packageName == currentLauncher ||
            packageName == context.packageName) {
            return AppBlockerResult(isBlocked = false)
        }

        // 1. INSTALLERS
        if (packageName.contains("packageinstaller") || packageName.contains("securitycheck")) {
            showBlockToast("🚫 Side-loading is disabled.")
            return AppBlockerResult(isBlocked = true)
        }

        // 2. NIGHT LOCK (Browsers only)
        if (isNightLockActive() && packageName in browserPackages) {
            showBlockToast("🌙 Night Lock: Browser is sleeping!")
            return AppBlockerResult(isBlocked = true)
        }

        // 3. PERMANENT AND USER-SELECTED APP BLOCKS
        if (packageName in hardcodedBlockedApps || packageName in userBlockedApps) {
            return AppBlockerResult(isBlocked = true)
        }

        return AppBlockerResult(isBlocked = false)
    }

    data class AppBlockerResult(
        val isBlocked: Boolean,
        val cheatHoursEndTime: Long = -1L,
        val cooldownEndTime: Long = -1L,
        val usageLimitReached: Boolean = false,
        val remainingUsage: Long = 0L,
        val usageLimit: Long = 0L
    )
}
