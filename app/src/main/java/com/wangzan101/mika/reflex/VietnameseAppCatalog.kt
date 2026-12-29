package com.wangzan101.mika.reflex

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import com.wangzan101.mika.core.reflex.VietnameseNormalizer

/**
 * Cached launcher catalog + Vietnamese popular app alias resolver with graceful web / Play Store fallback
 * so commands like "Mở YouTube", "Mở Zalo", or "Mở bản đồ" always open a working screen even on emulators.
 */
object VietnameseAppCatalog {
    sealed interface LaunchResult {
        data class OpenedApp(val displayName: String, val packageName: String? = null) : LaunchResult
        data class OpenedWebFallback(val displayName: String, val url: String) : LaunchResult
        data class OpenedStoreFallback(val displayName: String, val packageName: String) : LaunchResult
        data class NotFound(val rawQuery: String) : LaunchResult
    }

    private data class InstalledApp(
        val packageName: String,
        val activityName: String,
        val label: String,
        val labelLower: String,
        val labelAscii: String,
    )

    private data class KnownAppEntry(
        val displayName: String,
        val aliasesAscii: Set<String>,
        val packages: List<String> = emptyList(),
        val systemIntents: List<(Context) -> Intent?> = emptyList(),
        val webFallbackUrl: String? = null,
    )

    private const val CACHE_TTL_MS = 60_000L

    @Volatile private var cachedAtElapsedMs: Long = 0L
    @Volatile private var cachedApps: List<InstalledApp> = emptyList()

    private val KNOWN_APPS: List<KnownAppEntry> = listOf(
        KnownAppEntry(
            displayName = "Zalo",
            aliasesAscii = setOf("zalo"),
            packages = listOf("com.zing.zalo"),
            webFallbackUrl = "https://chat.zalo.me",
        ),
        KnownAppEntry(
            displayName = "YouTube",
            aliasesAscii = setOf("youtube", "yt"),
            packages = listOf("com.google.android.youtube"),
            webFallbackUrl = "https://m.youtube.com",
        ),
        KnownAppEntry(
            displayName = "YouTube Music",
            aliasesAscii = setOf("youtube music", "yt music"),
            packages = listOf("com.google.android.apps.youtube.music"),
            webFallbackUrl = "https://music.youtube.com",
        ),
        KnownAppEntry(
            displayName = "Grab",
            aliasesAscii = setOf("grab"),
            packages = listOf("com.grabtaxi.passenger"),
            webFallbackUrl = "https://www.grab.com/vn/",
        ),
        KnownAppEntry(
            displayName = "Xanh SM",
            aliasesAscii = setOf("xanh sm", "xanhsm", "taxi xanh"),
            packages = listOf("com.gsm.customer"),
            webFallbackUrl = "https://www.xanhsm.com",
        ),
        KnownAppEntry(
            displayName = "Be",
            aliasesAscii = setOf("be"),
            packages = listOf("xyz.be.customer"),
            webFallbackUrl = "https://be.com.vn",
        ),
        KnownAppEntry(
            displayName = "MoMo",
            aliasesAscii = setOf("momo", "vi momo"),
            packages = listOf("com.mservice.momotransfer"),
            webFallbackUrl = "https://momo.vn",
        ),
        KnownAppEntry(
            displayName = "ZaloPay",
            aliasesAscii = setOf("zalopay", "zalo pay", "vi zalopay"),
            packages = listOf("vn.com.vng.zalopay"),
            webFallbackUrl = "https://zalopay.vn",
        ),
        KnownAppEntry(
            displayName = "VNeID",
            aliasesAscii = setOf("vneid", "dinh danh dien tu"),
            packages = listOf("com.vnid"),
            webFallbackUrl = "https://vneid.gov.vn",
        ),
        KnownAppEntry(
            displayName = "Facebook",
            aliasesAscii = setOf("facebook", "fb"),
            packages = listOf("com.facebook.katana", "com.facebook.lite"),
            webFallbackUrl = "https://m.facebook.com",
        ),
        KnownAppEntry(
            displayName = "Messenger",
            aliasesAscii = setOf("messenger", "mess"),
            packages = listOf("com.facebook.orca", "com.facebook.mlite"),
            webFallbackUrl = "https://www.messenger.com",
        ),
        KnownAppEntry(
            displayName = "TikTok",
            aliasesAscii = setOf("tiktok"),
            packages = listOf("com.ss.android.ugc.trill", "com.zhiliaoapp.musically", "com.zhiliaoapp.musically.go"),
            webFallbackUrl = "https://www.tiktok.com",
        ),
        KnownAppEntry(
            displayName = "Bản đồ",
            aliasesAscii = setOf("ban do", "google maps", "maps", "map", "gg map", "gg maps"),
            packages = listOf("com.google.android.apps.maps", "com.google.android.apps.mapslite"),
            webFallbackUrl = "https://maps.google.com",
        ),
        KnownAppEntry(
            displayName = "Chrome",
            aliasesAscii = setOf("chrome", "google chrome", "trinh duyet", "web"),
            packages = listOf("com.android.chrome", "org.chromium.webview_shell"),
            systemIntents = listOf { Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com.vn")) },
            webFallbackUrl = "https://www.google.com.vn",
        ),
        KnownAppEntry(
            displayName = "Máy ảnh",
            aliasesAscii = setOf("may anh", "camera", "may chup anh", "may chup hinh"),
            packages = listOf("com.android.camera2", "com.google.android.GoogleCamera", "com.android.camera"),
            systemIntents = listOf(
                { Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA) },
                { Intent(MediaStore.ACTION_IMAGE_CAPTURE) },
            ),
        ),
        KnownAppEntry(
            displayName = "Điện thoại",
            aliasesAscii = setOf("dien thoai", "ban phim goi", "quay so"),
            packages = listOf("com.google.android.dialer", "com.android.dialer"),
            systemIntents = listOf { Intent(Intent.ACTION_DIAL) },
        ),
        KnownAppEntry(
            displayName = "Tin nhắn",
            aliasesAscii = setOf("tin nhan", "sms", "messages"),
            packages = listOf("com.google.android.apps.messaging", "com.android.messaging", "com.android.mms"),
            systemIntents = listOf(
                { ctx -> Telephony.Sms.getDefaultSmsPackage(ctx)?.let(ctx.packageManager::getLaunchIntentForPackage) },
                { Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING) },
                { Intent(Intent.ACTION_VIEW, Uri.parse("sms:")) },
            ),
        ),
        KnownAppEntry(
            displayName = "Báo thức",
            aliasesAscii = setOf("bao thuc", "dong ho", "clock"),
            packages = listOf("com.google.android.deskclock", "com.android.deskclock"),
            systemIntents = listOf { Intent(AlarmClock.ACTION_SHOW_ALARMS) },
        ),
        KnownAppEntry(
            displayName = "Cài đặt",
            aliasesAscii = setOf("cai dat", "settings"),
            packages = listOf("com.android.settings"),
            systemIntents = listOf { Intent(Settings.ACTION_SETTINGS) },
        ),
        KnownAppEntry(
            displayName = "Danh bạ",
            aliasesAscii = setOf("danh ba", "lien he", "contacts"),
            packages = listOf("com.google.android.contacts", "com.android.contacts"),
            systemIntents = listOf(
                { Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI) },
                { Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS) },
            ),
        ),
        KnownAppEntry(
            displayName = "Lịch",
            aliasesAscii = setOf("lich", "calendar", "google calendar"),
            packages = listOf("com.google.android.calendar", "com.android.calendar"),
            systemIntents = listOf { Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR) },
            webFallbackUrl = "https://calendar.google.com",
        ),
        KnownAppEntry(
            displayName = "Máy tính",
            aliasesAscii = setOf("may tinh", "calculator"),
            packages = listOf("com.sec.android.app.popupcalculator", "com.google.android.calculator", "com.android.calculator2", "com.miui.calculator", "com.coloros.calculator"),
            systemIntents = listOf { Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR) },
        ),
        KnownAppEntry(
            displayName = "Thư viện ảnh",
            aliasesAscii = setOf("thu vien", "thu vien anh", "anh", "bo suu tap", "photos", "google photos"),
            packages = listOf("com.google.android.apps.photos", "com.android.gallery3d"),
            systemIntents = listOf { Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY) },
        ),
        KnownAppEntry(
            displayName = "Shopee",
            aliasesAscii = setOf("shopee"),
            packages = listOf("com.shopee.vn"),
            webFallbackUrl = "https://shopee.vn",
        ),
        KnownAppEntry(
            displayName = "Lazada",
            aliasesAscii = setOf("lazada"),
            packages = listOf("com.lazada.android"),
            webFallbackUrl = "https://www.lazada.vn",
        ),
        KnownAppEntry(
            displayName = "Tiki",
            aliasesAscii = setOf("tiki"),
            packages = listOf("vn.tiki.app.tikiandroid"),
            webFallbackUrl = "https://tiki.vn",
        ),
        KnownAppEntry(
            displayName = "Zing MP3",
            aliasesAscii = setOf("zing mp3", "zing"),
            packages = listOf("com.zing.mp3"),
            webFallbackUrl = "https://zingmp3.vn",
        ),
        KnownAppEntry(
            displayName = "VnExpress",
            aliasesAscii = setOf("vnexpress", "bao vnexpress"),
            packages = listOf("fr.playsoft.vnexpress"),
            webFallbackUrl = "https://vnexpress.net",
        ),
    )

    private val ALIAS_LOOKUP: Map<String, KnownAppEntry> by lazy {
        buildMap {
            for (entry in KNOWN_APPS) {
                for (alias in entry.aliasesAscii) {
                    put(alias, entry)
                }
            }
        }
    }

    /** Known package names for an alias ("youtube", "ban do", "zalo"), most common first; empty when unknown. */
    fun packagesFor(aliasAscii: String): List<String> = ALIAS_LOOKUP[aliasAscii]?.packages.orEmpty()

    fun launch(context: Context, rawTarget: String): LaunchResult {
        val norm = VietnameseNormalizer.analyze(rawTarget)
        val asciiTarget = norm.ascii.removePrefix("ung dung ").removePrefix("app ").removePrefix("phan mem ").trim()
        if (asciiTarget.isEmpty()) return LaunchResult.NotFound(rawTarget)

        val pm = context.packageManager
        val known = ALIAS_LOOKUP[asciiTarget]
        if (known != null) {
            // 1. Try known native packages
            for (pkg in known.packages) {
                val launchIntent = runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull()
                if (launchIntent != null && tryStart(context, launchIntent)) {
                    return LaunchResult.OpenedApp(known.displayName, pkg)
                }
            }
            // 2. Try installed launcher apps matching any alias or package
            val installed = launcherApps(context)
            val matchedInstalled = installed.firstOrNull { app ->
                app.packageName in known.packages || app.labelAscii in known.aliasesAscii
            }
            if (matchedInstalled != null && tryStartComponent(context, matchedInstalled)) {
                return LaunchResult.OpenedApp(known.displayName, matchedInstalled.packageName)
            }
            // 3. Try standard Android semantic intents (Camera, Dialer, SMS, Alarms, Settings, Contacts)
            for (factory in known.systemIntents) {
                val intent = runCatching { factory(context) }.getOrNull() ?: continue
                if (tryStart(context, intent)) {
                    return LaunchResult.OpenedApp(known.displayName)
                }
            }
            // 4. Graceful browser fallback (critical on emulators or phones without third-party apps installed)
            if (known.webFallbackUrl != null) {
                val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(known.webFallbackUrl))
                if (tryStart(context, webIntent)) {
                    return LaunchResult.OpenedWebFallback(known.displayName, known.webFallbackUrl)
                }
            }
            // 5. Play Store fallback
            val primaryPkg = known.packages.firstOrNull()
            if (primaryPkg != null) {
                val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$primaryPkg"))
                if (tryStart(context, marketIntent)) {
                    return LaunchResult.OpenedStoreFallback(known.displayName, primaryPkg)
                }
                val storeWebIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=$primaryPkg"),
                )
                if (tryStart(context, storeWebIntent)) {
                    return LaunchResult.OpenedStoreFallback(known.displayName, primaryPkg)
                }
            }
        }

        // Dynamic lookup across all installed launcher activities
        val candidate = installedLike(context, norm.cleaned, asciiTarget)

        if (candidate != null) {
            val byPkg = runCatching { pm.getLaunchIntentForPackage(candidate.packageName) }.getOrNull()
            if ((byPkg != null && tryStart(context, byPkg)) || tryStartComponent(context, candidate)) {
                return LaunchResult.OpenedApp(candidate.label, candidate.packageName)
            }
        }

        return LaunchResult.NotFound(rawTarget)
    }

    private fun installedLike(context: Context, cleaned: String, asciiTarget: String): InstalledApp? {
        val installed = launcherApps(context)
        return installed.firstOrNull { it.labelLower == cleaned || it.labelAscii == asciiTarget }
            ?: installed.firstOrNull { it.labelAscii.split(' ').contains(asciiTarget) || it.labelAscii.startsWith("$asciiTarget ") }
            ?: installed.firstOrNull { asciiTarget.length >= 3 && (it.labelAscii.contains(asciiTarget) || it.packageName.substringAfterLast('.').equals(asciiTarget, ignoreCase = true)) }
    }

    /** [rawTarget] names an app that can be opened here: "youtube" does, a misheard "youtue" does not. */
    fun knows(context: Context, rawTarget: String): Boolean {
        val norm = VietnameseNormalizer.analyze(rawTarget)
        val ascii = norm.ascii.removePrefix("ung dung ").removePrefix("app ").removePrefix("phan mem ").trim()
        return ascii.isNotEmpty() && (ascii in ALIAS_LOOKUP || installedLike(context, norm.cleaned, ascii) != null)
    }

    /** The installed app meant by [rawTarget]; null when there is none, or when it is reached another way (the camera, a web page). */
    fun packageOf(context: Context, rawTarget: String): String? {
        val norm = VietnameseNormalizer.analyze(rawTarget)
        val ascii = norm.ascii.removePrefix("ung dung ").removePrefix("app ").removePrefix("phan mem ").trim()
        if (ascii.isEmpty()) return null
        val known = ALIAS_LOOKUP[ascii] ?: return installedLike(context, norm.cleaned, ascii)?.packageName
        return known.packages.firstOrNull { runCatching { context.packageManager.getLaunchIntentForPackage(it) }.getOrNull() != null }
    }

    /** Only when [rawTarget] is exactly an installed app's name or one of its nicknames: nothing is guessed. */
    fun exactly(context: Context, rawTarget: String): String? {
        val ascii = VietnameseNormalizer.analyze(rawTarget).ascii.trim()
        if (ascii.isEmpty()) return null
        ALIAS_LOOKUP[ascii]?.let { k -> return k.packages.firstOrNull { runCatching { context.packageManager.getLaunchIntentForPackage(it) }.getOrNull() != null } }
        return launcherApps(context).filter { VietnameseNormalizer.analyze(it.label).ascii.trim() == ascii }.singleOrNull()?.packageName
    }

    fun invalidateCache() {
        cachedAtElapsedMs = 0L
    }

    private fun launcherApps(context: Context): List<InstalledApp> {
        val now = SystemClock.elapsedRealtime()
        val existing = cachedApps
        if (existing.isNotEmpty() && now - cachedAtElapsedMs < CACHE_TTL_MS) {
            return existing
        }
        val pm = context.packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching { pm.queryIntentActivities(query, 0) }.getOrDefault(emptyList())
        val ownPkg = context.packageName
        val scanned = resolved.mapNotNull { info ->
            val ai = info.activityInfo ?: return@mapNotNull null
            if (ai.packageName == ownPkg) return@mapNotNull null
            val label = runCatching { info.loadLabel(pm).toString().trim() }.getOrNull()
                ?.takeIf { it.isNotEmpty() } ?: ai.packageName
            val lower = label.lowercase()
            InstalledApp(
                packageName = ai.packageName,
                activityName = ai.name,
                label = label,
                labelLower = lower,
                labelAscii = VietnameseNormalizer.stripDiacritics(lower).trim(),
            )
        }.distinctBy { "${it.packageName}/${it.activityName}" }

        if (scanned.isNotEmpty()) {
            cachedApps = scanned
            cachedAtElapsedMs = now
        }
        return scanned
    }

    private fun tryStartComponent(context: Context, app: InstalledApp): Boolean {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(app.packageName, app.activityName))
        return tryStart(context, intent)
    }

    private fun tryStart(context: Context, intent: Intent): Boolean = runCatching {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
