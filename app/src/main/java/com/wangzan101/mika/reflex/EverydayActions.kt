package com.wangzan101.mika.reflex

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.provider.MediaStore
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.core.reflex.ReflexIntent
import com.wangzan101.mika.core.reflex.ReflexOutcome
import com.wangzan101.mika.settings.ProviderStore
import com.wangzan101.mika.velahub.zalo.ZaloDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * The everyday requests of [com.wangzan101.mika.core.reflex.VietnameseEverydayCommands]: weather and news read aloud,
 * the camera, SMS, and Zalo (delegated to [ZaloDriver]). Anything that cannot finish here goes to the agent.
 */
internal class EverydayActions(
    private val app: MikaApp,
    private val findContact: (String) -> Pair<String, String>?,
) {
    internal val zalo by lazy { ZaloDriver(app, findContact) }

    suspend fun run(intent: ReflexIntent): ReflexOutcome = when (intent) {
        is ReflexIntent.Weather -> weather(intent)
        ReflexIntent.ReadNews -> news()
        is ReflexIntent.OpenCamera -> camera(intent)
        is ReflexIntent.ComposeSms -> sms(intent)
        is ReflexIntent.ZaloRead -> zalo.read(intent.target)
        is ReflexIntent.ZaloSend -> zalo.send(intent.target, intent.body)
        ReflexIntent.SendDraft -> zalo.sendDraft()
        is ReflexIntent.ZaloChat -> zalo.chat(intent.target, intent.call, intent.video)
        is ReflexIntent.LookHelp -> {
            // the camera screen speaks for itself (what to do, then the answer)
            com.wangzan101.mika.velahub.look.ui.LookActivity.open(app, intent.mode, intent.question)
            ReflexOutcome.Handled("", "Nhìn giúp: mở máy ảnh", actionTag = "look")
        }
        is ReflexIntent.Emergency -> {
            com.wangzan101.mika.velahub.sos.EmergencyActivity.open(app, intent.reason)
            ReflexOutcome.Handled("", "Khẩn cấp: chuẩn bị báo người nhà", actionTag = "emergency")
        }
        else -> ReflexOutcome.PassToSystem2
    }

    // --- Weather ----------------------------------------------------------------------------------------------------------

    private suspend fun weather(intent: ReflexIntent.Weather): ReflexOutcome = withContext(Dispatchers.IO) {
        val result = withTimeoutOrNull(WEB_TIMEOUT_MS) {
            val (lat, lon, name) = intent.place?.let { geocode(it) } ?: here()?.let { Triple(it.latitude, it.longitude, null) }
                ?: return@withTimeoutOrNull null
            val url = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
                .addQueryParameter("latitude", "%.4f".format(java.util.Locale.ROOT, lat))
                .addQueryParameter("longitude", "%.4f".format(java.util.Locale.ROOT, lon))
                .addQueryParameter("current", "temperature_2m,weather_code")
                .addQueryParameter("daily", "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max")
                .addQueryParameter("timezone", "auto")
                .addQueryParameter("forecast_days", "2")
                .build()
            val json = get(url.toString()) ?: return@withTimeoutOrNull null
            WeatherSpeech.from(JSONObject(json), name ?: intent.place, intent.dayOffset)
        }
        if (result == null) {
            launchFirst(DeepLinkPlans.webSearch(if (intent.dayOffset == 1) "thời tiết ngày mai" else "thời tiết hôm nay"),
                ActivityStarter { spec -> runCatching { app.startActivity(spec.toIntent()); true }.getOrDefault(false) })
        } else {
            ReflexOutcome.Handled(result, actionTag = "weather")
        }
    }

    private fun geocode(place: String): Triple<Double, Double, String>? {
        val url = "https://geocoding-api.open-meteo.com/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("name", place).addQueryParameter("count", "1").addQueryParameter("language", "vi")
            .build()
        val hit = get(url.toString())?.let { JSONObject(it).optJSONArray("results")?.optJSONObject(0) } ?: return null
        // Open-Meteo spells Đ with the Icelandic Ð, which TTS reads as a foreign letter
        return Triple(hit.getDouble("latitude"), hit.getDouble("longitude"), hit.optString("name", place).replace('Ð', 'Đ'))
    }

    @SuppressLint("MissingPermission")
    private fun here(): Location? {
        val fine = app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val lm = app.getSystemService(LocationManager::class.java) ?: return null
        return listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    // --- News ---------------------------------------------------------------------------------------------------------------

    private suspend fun news(): ReflexOutcome = withContext(Dispatchers.IO) {
        val titles = withTimeoutOrNull(WEB_TIMEOUT_MS) { get(NEWS_RSS)?.let(NewsSpeech::titles) }.orEmpty()
        if (titles.isEmpty()) {
            return@withContext launchFirst(
                listOf(LaunchSpec(Intent.ACTION_VIEW, data = "https://vnexpress.net", note = "Đã mở trang tin tức.", tag = "news_web")),
                ActivityStarter { spec -> runCatching { app.startActivity(spec.toIntent()); true }.getOrDefault(false) },
            )
        }
        ReflexOutcome.Handled(NewsSpeech.spoken(titles), NewsSpeech.display(titles), actionTag = "news")
    }

    // --- Camera -------------------------------------------------------------------------------------------------------------

    private fun camera(intent: ReflexIntent.OpenCamera): ReflexOutcome {
        val action = if (intent.video) MediaStore.INTENT_ACTION_VIDEO_CAMERA else MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
        val i = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.selfie) {
            i.putExtra("android.intent.extras.CAMERA_FACING", 1)
            i.putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
            i.putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
        }
        val ok = runCatching { app.startActivity(i); true }.getOrDefault(false)
        if (!ok) return ReflexOutcome.PassToSystem2
        val said = when {
            intent.video -> "Máy quay đây, bấm nút đỏ để bắt đầu quay nhé."
            intent.selfie -> "Máy ảnh mặt trước đây, bấm nút tròn để chụp nhé."
            else -> "Máy ảnh đây, bấm nút tròn để chụp nhé."
        }
        return ReflexOutcome.Handled(said, actionTag = "camera")
    }

    // --- SMS ----------------------------------------------------------------------------------------------------------------

    private suspend fun sms(intent: ReflexIntent.ComposeSms): ReflexOutcome {
        val digits = intent.target.replace(Regex("""[\s.\-]"""), "")
        val (name, number) = if (digits.matches(Regex("""\+?\d{3,15}"""))) intent.target to digits
        else withContext(Dispatchers.IO) { findContact(intent.target) } ?: return ReflexOutcome.Handled(
            "Không thấy ${intent.target} trong danh bạ.", actionTag = "sms_no_contact",
        )
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val body = intent.body.trim().replaceFirstChar { it.titlecase() }
        if (body.isNotBlank()) i.putExtra("sms_body", body)
        if (!runCatching { app.startActivity(i); true }.getOrDefault(false)) return ReflexOutcome.PassToSystem2
        val said = if (intent.body.isBlank()) "Đã mở tin nhắn với $name."
        else "Đã soạn tin cho $name: $body. Bấm nút Gửi là xong."
        return ReflexOutcome.Handled(said, actionTag = "sms_compose")
    }

    private fun get(url: String): String? = runCatching {
        ProviderStore.shortHttp.newCall(Request.Builder().url(url).header("User-Agent", "Vela").build()).execute().use { r ->
            if (r.isSuccessful) r.body?.string() else null
        }
    }.getOrNull()

    private companion object {
        const val WEB_TIMEOUT_MS = 6_000L
        const val NEWS_RSS = "https://vnexpress.net/rss/tin-moi-nhat.rss"
    }
}

/** Open-Meteo forecast → one or two spoken Vietnamese sentences. */
internal object WeatherSpeech {
    fun from(json: JSONObject, place: String?, dayOffset: Int): String? {
        val daily = json.optJSONObject("daily") ?: return null
        val i = dayOffset.coerceIn(0, 1)
        val code = daily.optJSONArray("weather_code")?.optInt(i) ?: return null
        val hi = daily.optJSONArray("temperature_2m_max")?.optDouble(i)?.roundToInt() ?: return null
        val lo = daily.optJSONArray("temperature_2m_min")?.optDouble(i)?.roundToInt() ?: return null
        val rain = daily.optJSONArray("precipitation_probability_max")?.optInt(i)
        val now = json.optJSONObject("current")
        return speak(place, dayOffset, describe(code), lo, hi, rain,
            nowTemp = now?.optDouble("temperature_2m")?.takeIf { !it.isNaN() }?.roundToInt(),
            nowDesc = now?.optInt("weather_code", -1)?.takeIf { it >= 0 }?.let(::describe))
    }

    fun speak(place: String?, dayOffset: Int, desc: String, lo: Int, hi: Int, rain: Int?, nowTemp: Int?, nowDesc: String?): String = buildString {
        val where = place?.let { " ở $it" }.orEmpty()
        if (dayOffset == 0 && nowTemp != null && nowDesc != null) {
            append("Bây giờ$where trời $nowDesc, $nowTemp độ. Hôm nay từ $lo đến $hi độ")
        } else {
            append(if (dayOffset == 1) "Ngày mai" else "Hôm nay").append(where).append(" trời $desc, từ $lo đến $hi độ")
        }
        if (rain != null) append(", khả năng mưa $rain phần trăm")
        append('.')
        when {
            rain != null && rain >= 60 -> append(" Nhớ mang áo mưa nhé.")
            hi >= 35 -> append(" Trời nóng, nhớ uống đủ nước nhé.")
            lo <= 15 -> append(" Trời lạnh, nhớ mặc ấm nhé.")
        }
    }

    fun describe(code: Int): String = when (code) {
        0 -> "nắng đẹp"
        1, 2 -> "ít mây"
        3 -> "nhiều mây"
        45, 48 -> "có sương mù"
        51, 53, 55, 56, 57 -> "mưa phùn"
        61, 63, 80, 81 -> "có mưa"
        65, 82 -> "mưa to"
        66, 67 -> "mưa lạnh"
        71, 73, 75, 77, 85, 86 -> "có tuyết"
        95, 96, 99 -> "có giông"
        else -> "nhiều mây"
    }
}

/** RSS → the newest headlines, spoken as a short numbered list. */
internal object NewsSpeech {
    private val ITEM_TITLE = Regex("""<item>.*?<title>(?:<!\[CDATA\[)?\s*(.*?)\s*(?:]]>)?</title>""", RegexOption.DOT_MATCHES_ALL)

    fun titles(rss: String, max: Int = 3): List<String> =
        ITEM_TITLE.findAll(rss).map { unescape(it.groupValues[1]).trim() }.filter { it.isNotEmpty() }.take(max).toList()

    fun spoken(titles: List<String>): String = buildString {
        append("Tin mới nhất. ")
        val order = listOf("Một", "Hai", "Ba", "Bốn", "Năm")
        titles.forEachIndexed { i, t -> append(order.getOrElse(i) { "${i + 1}" }).append(", ").append(t.trimEnd('.')).append(". ") }
    }.trim()

    fun display(titles: List<String>): String = titles.mapIndexed { i, t -> "${i + 1}. $t" }.joinToString("\n")

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")
}
