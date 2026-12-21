package com.wangzan101.mika.reflex

import android.app.SearchManager
import android.content.Intent
import android.provider.MediaStore
import android.view.KeyEvent
import com.wangzan101.mika.core.reflex.ReflexIntent.MediaAction
import com.wangzan101.mika.core.reflex.ReflexOutcome
import java.net.URLEncoder

/**
 * One way to do a deep-link reflex, as plain data so the choice and its fallbacks are testable on the JVM.
 * [AndroidReflexExecutor] turns it into an [Intent]; a missing app makes `startActivity` throw and the next spec is tried.
 */
internal data class LaunchSpec(
    val action: String,
    val data: String? = null,
    val packageName: String? = null,
    val extras: Map<String, String> = emptyMap(),
    val categories: List<String> = emptyList(),
    /** Chat note shown when this spec is the one that opened. */
    val note: String,
    val tag: String,
)

/** Starts one [LaunchSpec]; false when no app takes it. */
internal fun interface ActivityStarter {
    fun start(spec: LaunchSpec): Boolean
}

/**
 * Try [plan] in order and stop at the first spec that starts. Silent like Skydive (it just acts): nothing spoken, a short
 * note in the chat. Nothing starts -> [ReflexOutcome.PassToSystem2] so the agent can still try.
 */
internal fun launchFirst(plan: List<LaunchSpec>, starter: ActivityStarter): ReflexOutcome {
    for (spec in plan) {
        if (starter.start(spec)) return ReflexOutcome.Handled(spokenReply = "", displayReply = spec.note, actionTag = spec.tag)
    }
    return ReflexOutcome.PassToSystem2
}

internal object DeepLinkPlans {
    const val YOUTUBE_PACKAGE = "com.google.android.youtube"
    const val YOUTUBE_MUSIC_PACKAGE = "com.google.android.apps.youtube.music"
    const val MAPS_PACKAGE = "com.google.android.apps.maps"
    const val ZALO_PACKAGE = "com.zing.zalo"

    /** "Unstructured" focus of MEDIA_PLAY_FROM_SEARCH: the player decides whether the words are a song, artist or genre. */
    const val MEDIA_FOCUS_ANY = "vnd.android.cursor.item/*"

    /** Percent-encoding for URIs (%20 for spaces, which `geo:` and `google.navigation:` need). */
    fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    fun youTube(query: String, youtubePackages: List<String> = listOf(YOUTUBE_PACKAGE)): List<LaunchSpec> {
        val url = "https://www.youtube.com/results?search_query=${encode(query)}"
        val inApp = "Đã tìm trên YouTube: $query."
        return youtubePackages.map { pkg ->
            LaunchSpec(Intent.ACTION_SEARCH, packageName = pkg, extras = mapOf(SearchManager.QUERY to query), note = inApp, tag = "youtube_search")
        } + youtubePackages.map { pkg ->
            LaunchSpec(Intent.ACTION_VIEW, data = url, packageName = pkg, note = inApp, tag = "youtube_search")
        } + LaunchSpec(Intent.ACTION_VIEW, data = url, note = "Đã tìm trên YouTube bằng trình duyệt: $query.", tag = "youtube_search_web")
    }

    private val TO_LISTEN = Regex("""^(?:nhạc|bài|ca khúc|liên khúc|cải lương|vọng cổ|tân cổ|dân ca|bolero|chèo|quan họ|truyện|kinh|kể chuyện)(?!\p{L})""", RegexOption.IGNORE_CASE)

    /** "Mở youtube nhạc bolero" wants to hear it, not a page of results that begins with advertisements. */
    fun wantsToListen(query: String): Boolean = TO_LISTEN.containsMatchIn(query.trim())

    /**
     * The phone's music player first (MEDIA_PLAY_FROM_SEARCH, what "Ok Google, play …" uses). An empty [query] asks the player
     * to play anything; without one, YouTube Music is opened. A song with no player that takes it is searched on YouTube.
     */
    fun music(query: String, youtubePackages: List<String> = listOf(YOUTUBE_PACKAGE)): List<LaunchSpec> {
        val fromSearch = LaunchSpec(
            MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH,
            extras = mapOf(SearchManager.QUERY to query, MediaStore.EXTRA_MEDIA_FOCUS to MEDIA_FOCUS_ANY),
            note = if (query.isEmpty()) "Đã bật nhạc." else "Đang mở nhạc: $query.",
            tag = "music_play",
        )
        // a player by name: left open, Android asks which app to use, a question nobody should have to read
        // YouTube first: it starts playing without an account, where YouTube Music may stop at its sign-in page
        val named = (youtubePackages + YOUTUBE_MUSIC_PACKAGE).map { fromSearch.copy(packageName = it) }
        if (query.isNotEmpty()) return named + youTube(query, youtubePackages) + fromSearch
        return named + listOf(
            fromSearch,
            LaunchSpec(
                Intent.ACTION_MAIN,
                packageName = YOUTUBE_MUSIC_PACKAGE,
                categories = listOf(Intent.CATEGORY_LAUNCHER),
                note = "Đã mở YouTube Music.",
                tag = "music_open_app",
            ),
            LaunchSpec(Intent.ACTION_VIEW, data = "https://music.youtube.com", note = "Đã mở YouTube Music bằng trình duyệt.", tag = "music_web"),
        )
    }

    fun maps(place: String, directions: Boolean, mapsPackage: String = MAPS_PACKAGE): List<LaunchSpec> {
        val q = encode(place)
        val geo = "geo:0,0?q=$q"
        return if (directions) {
            val note = "Đã chỉ đường đến $place."
            listOf(
                LaunchSpec(Intent.ACTION_VIEW, data = "google.navigation:q=$q", packageName = mapsPackage, note = note, tag = "maps_directions"),
                LaunchSpec(Intent.ACTION_VIEW, data = geo, note = "Đã mở bản đồ đến $place.", tag = "maps_geo"),
                LaunchSpec(
                    Intent.ACTION_VIEW,
                    data = "https://www.google.com/maps/dir/?api=1&destination=$q",
                    note = "Đã chỉ đường đến $place bằng trình duyệt.",
                    tag = "maps_directions_web",
                ),
            )
        } else {
            val note = "Đã tìm trên bản đồ: $place."
            listOf(
                LaunchSpec(Intent.ACTION_VIEW, data = geo, packageName = mapsPackage, note = note, tag = "maps_search"),
                LaunchSpec(Intent.ACTION_VIEW, data = geo, note = note, tag = "maps_geo"),
                LaunchSpec(
                    Intent.ACTION_VIEW,
                    data = "https://www.google.com/maps/search/?api=1&query=$q",
                    note = "Đã tìm trên bản đồ bằng trình duyệt: $place.",
                    tag = "maps_search_web",
                ),
            )
        }
    }

    /** The app's own search page by its web address, which the app opens itself; without the app, the browser does. */
    fun appSearch(app: com.wangzan101.mika.core.reflex.SearchApp, query: String): List<LaunchSpec> {
        val q = encode(query)
        val (name, url, packages) = when (app) {
            com.wangzan101.mika.core.reflex.SearchApp.Shopee -> Triple("Shopee", "https://shopee.vn/search?keyword=$q", listOf("com.shopee.vn"))
            com.wangzan101.mika.core.reflex.SearchApp.Lazada -> Triple("Lazada", "https://www.lazada.vn/catalog/?q=$q", listOf("com.lazada.android"))
            com.wangzan101.mika.core.reflex.SearchApp.Tiki -> Triple("Tiki", "https://tiki.vn/search?q=$q", listOf("vn.tiki.app.tikiandroid"))
            com.wangzan101.mika.core.reflex.SearchApp.TikTok -> Triple("TikTok", "https://www.tiktok.com/search?q=$q", listOf("com.ss.android.ugc.trill", "com.zhiliaoapp.musically"))
            com.wangzan101.mika.core.reflex.SearchApp.Facebook -> Triple("Facebook", "https://www.facebook.com/search/top?q=$q", listOf("com.facebook.katana"))
            com.wangzan101.mika.core.reflex.SearchApp.ZingMp3 -> Triple("Zing MP3", "https://zingmp3.vn/tim-kiem/tat-ca?q=$q", listOf("com.zing.mp3"))
            com.wangzan101.mika.core.reflex.SearchApp.PlayStore -> Triple("CH Play", "https://play.google.com/store/search?q=$q&c=apps", listOf("com.android.vending"))
        }
        return packages.map { LaunchSpec(Intent.ACTION_VIEW, data = url, packageName = it, note = "Đã tìm $query trên $name.", tag = "app_search") } +
            LaunchSpec(Intent.ACTION_VIEW, data = url, note = "Đã tìm $query trên trang $name.", tag = "app_search_web")
    }

    fun webSearch(query: String): List<LaunchSpec> = listOf(
        // the page in the default browser first: the search action makes Android ask which app, a question nobody should have to read
        LaunchSpec(
            Intent.ACTION_VIEW,
            data = "https://www.google.com/search?q=${encode(query)}",
            note = "Đã tìm trên Google: $query.",
            tag = "web_search_browser",
        ),
        LaunchSpec(Intent.ACTION_WEB_SEARCH, extras = mapOf(SearchManager.QUERY to query), note = "Đã tìm trên Google: $query.", tag = "web_search"),
    )

    /**
     * The Zalo chat with [phone] (zalo.me link, which the Zalo app claims). Nothing is dialled: for [call] the note tells the
     * user where Zalo's own call button is.
     */
    fun zalo(phone: String, name: String, call: Boolean, zaloPackages: List<String> = listOf(ZALO_PACKAGE)): List<LaunchSpec> {
        val url = "https://zalo.me/$phone"
        val note = if (call) "Đã mở Zalo với $name, bấm nút gọi để gọi." else "Đã mở Zalo với $name."
        return zaloPackages.map { pkg ->
            LaunchSpec(Intent.ACTION_VIEW, data = url, packageName = pkg, note = note, tag = if (call) "zalo_call_chat" else "zalo_chat")
        } + LaunchSpec(Intent.ACTION_VIEW, data = url, note = "Đã mở Zalo với $name bằng trình duyệt.", tag = "zalo_web")
    }

    /** A number zalo.me accepts (digits, "84…" or "0…"), or null. */
    fun zaloPhone(raw: String): String? {
        val digits = raw.trim().removePrefix("+").filter { it.isDigit() }
        if (digits.length !in 9..13) return null
        if (raw.any { !it.isDigit() && it !in " .-+()" }) return null
        return digits
    }
}

/** What media keys need from [android.media.AudioManager] (an interface so the decision is testable on the JVM). */
internal interface MediaKeys {
    /** Some app is playing audio right now. */
    val musicActive: Boolean
    fun press(keyCode: Int): Boolean
}

internal fun mediaKeyCode(action: MediaAction): Int = when (action) {
    MediaAction.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
    MediaAction.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
    MediaAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
    MediaAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
}

/** Press the media key for [action]. Silent; no audio service or a refused key -> [ReflexOutcome.PassToSystem2]. */
internal fun mediaControl(action: MediaAction, keys: MediaKeys?): ReflexOutcome {
    if (keys == null || !keys.press(mediaKeyCode(action))) return ReflexOutcome.PassToSystem2
    val (note, tag) = when (action) {
        MediaAction.PAUSE -> "Đã tạm dừng nhạc." to "media_pause"
        MediaAction.PLAY -> "Đã phát tiếp." to "media_play"
        MediaAction.NEXT -> "Đã chuyển bài tiếp theo." to "media_next"
        MediaAction.PREVIOUS -> "Đã quay lại bài trước." to "media_previous"
    }
    return ReflexOutcome.Handled(spokenReply = "", displayReply = note, actionTag = tag)
}

/**
 * A bare "dừng" / "tạm dừng" stops Vela's own work first (a task or Vela talking); only when Vela is idle and some app is
 * playing does it pause that music instead.
 */
internal fun bareStopPausesMedia(activeRuns: Int, velaSpeaking: Boolean, musicActive: Boolean): Boolean =
    activeRuns == 0 && !velaSpeaking && musicActive

internal const val MEDIA_RESUME_WINDOW_MS = 30 * 60_000L

/** A bare "tiếp tục" with no task to resume plays again what a reflex paused recently. */
internal fun bareResumePlaysMedia(activeRuns: Int, mediaPausedAtMs: Long, nowMs: Long): Boolean =
    activeRuns == 0 && mediaPausedAtMs > 0 && nowMs - mediaPausedAtMs in 0..MEDIA_RESUME_WINDOW_MS
