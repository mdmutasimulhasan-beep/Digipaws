package nethical.digipaws.blockers

import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Calendar

class AppBlocker(private val context: Context) : BaseBlocker() {

    private val fileBlockedWebsites = HashSet<String>()

    // --- NIGHT LOCK CONFIG ---
    private val SLEEP_HOUR = 0 // 12:00 AM
    private val WAKE_HOUR = 6  // 06:00 AM

    private val browserPackages = setOf(
        "com.brave.browser", "com.android.chrome", "org.mozilla.firefox",
        "com.opera.browser", "com.microsoft.emmx", "com.duckduckgo.mobile.android",
        "com.sec.android.app.sbrowser"
    )

    // 1. KEYWORDS
    private val blockedKeywords = setOf(
        "nude", "deepfake", "sextape", "celebleak", "leaked", "fap", "hot-celebs",
        "breast", "breastfeding", "choti", "chodon", "magi", "viral", "ojachar", "cuckold", "cuck",
        "chodon", "choda", "choda-chodi", "chudir", "khanki", "magir",
        "চটি", "চটিগল্প", "সেক্স", "চোদন", "চোদা", "চুদি", "খানকি", "মাগি", "বাল", "চুদিরভাই", "গুদ", "যৌন-মিলন",
        "অশ্লীল", "গোপন-ভিডিও", "ল্যাংটা", "নগ্ন", "পুটকি", "ভোদা", "গোয়া"
    )

    // 2. MANUAL WEBSITES
    private val manualBlockedWebsites = setOf(
        "t.me", "telegram.org", "terabox.com", "facebook.com", "m.facebook.com",
        "instagram.com", "tiktok.com", "twitter.com", "x.com", "netflix.com",
        "hotpic.cc", "celebmasta.com", "calebjihad.com", "mrdeepfakes.com",
        "deepfakesweb.com", "babeopedia.com", "socialgrep.com",
        "mlwbd.com", "mlwbd.info", "mlwbd.red",
        "movies4u.vip", "movies4u.com", "movies4u.co",
        "moviesflix.com", "moviesflix.in", "themoviesflix.co", "moviesflix.one",
        "dotmovies.com", "vegamovies.com", "katmoviehd.com","youtube.com",
        "m.youtube.com",
        "www.youtube.com",
        "youtu.be",
        "googlevideo.com", // This blocks the actual video player data
        "ytimg.com"
    )

    // 3. SPECIFIC APP BLOCKING
    private val hardcodedBlockedApps = setOf(
        "org.telegram.messenger", "org.thunderdog.challegram", "com.dubox.drive",
        "com.facebook.katana", "com.facebook.lite", "com.instagram.android",
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.twitter.android",
        "com.google.android.youtube", "com.netflix.mediaclient","com.piah.hotapp",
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
        "com.coloros.safecenter",   // Realme Security/Installer UI
        "com.realme.securitycheck", // Realme specific check
        "com.heytap.appplatform"    // Realme/Oppo app market services
    )

    init {
        loadBlocklistFromFile()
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
                val inputStream = context.assets.open(fileName)
                val reader = BufferedReader(InputStreamReader(inputStream))
                reader.useLines { lines ->
                    lines.forEach { line ->
                        val trimmedLine = line.trim()
                        if (trimmedLine.isNotEmpty() && !trimmedLine.startsWith("#")) {
                            val parts = trimmedLine.split(Regex("\\s+"))
                            val domain = if (parts.size >= 2) parts[1] else parts[0]
                            val cleanDomain = domain.lowercase().trim()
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

    // --- WEBSITE CHECK LOGIC ---
    fun isWebSiteBlocked(urlText: String?): Boolean {
        if (isNightLockActive()) {
            showBlockToast("🌙 Night Lock: Browsing is disabled until 6 AM")
            return true
        }

        if (urlText.isNullOrBlank()) return false
        val cleanUrl = urlText.lowercase().trim()

        if (blockedKeywords.any { cleanUrl.contains(it) }) return true
        if (manualBlockedWebsites.any { cleanUrl.contains(it) }) return true

        val domainOnly = cleanUrl
            .replace("https://", "").replace("http://", "")
            .replace("www.", "").split("/")[0]

        return fileBlockedWebsites.contains(domainOnly)
    }

    // --- APP CHECK LOGIC ---
    fun doesAppNeedToBeBlocked(packageName: String): AppBlockerResult {
        val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME) }
        val resolveInfo = context.packageManager.resolveActivity(intent, 0)
        val currentLauncher = resolveInfo?.activityInfo?.packageName

        // INJECTED: Added com.android.systemui to prevent blocking the Recents/Switching screen
        if (packageName == "com.android.settings" ||
            packageName == "com.android.systemui" ||
            packageName == currentLauncher ||
            packageName == context.packageName) {
            return AppBlockerResult(isBlocked = false)
        }

        // 1. SMART CATCH FOR INSTALLERS
        if (packageName.contains("packageinstaller") || packageName.contains("securitycheck")) {
            showBlockToast("🚫 Side-loading is disabled.")
            return AppBlockerResult(isBlocked = true)
        }

        // 2. NIGHT LOCK (Browsers only)
        if (isNightLockActive() && browserPackages.contains(packageName)) {
            showBlockToast("🌙 Night Lock: Browser is sleeping!")
            return AppBlockerResult(isBlocked = true)
        }

        // 3. PERMANENT APP BLOCKS
        if (hardcodedBlockedApps.contains(packageName)) {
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

