package com.wangzan101.mika.velahub.read

import android.content.Context
import com.wangzan101.mika.core.reflex.live.Recital
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** The stories that come with Vela (folk tales, told anew by the team), and the place where reading stopped. */
internal object ReadingStore {
    private const val FOLDER = "truyen"
    private const val LAST = "vela_reading.json"

    fun stories(context: Context): List<Recital> = context.assets.list(FOLDER).orEmpty().sorted().mapNotNull { f ->
        runCatching { context.assets.open("$FOLDER/$f").bufferedReader().use { it.readText() } }.getOrNull()?.trim()?.let { t -> Recital.of(t.substringBefore('\n').trim(), t.substringAfter('\n')) }
    }

    /** The one asked for; without a name the one read longest ago. Null when [name] is none of them. */
    fun story(context: Context, name: String?): Recital? {
        val all = stories(context)
        if (name == null) {
            val read = prefs(context)
            return all.minByOrNull { read.getLong(it.title, 0L) }
        }
        return Recital.pick(name, all.map { it.title })?.let { t -> all.first { it.title == t } }
    }

    /** Reading [r] has come to sentence [at]. */
    fun at(context: Context, r: Recital, at: Int) {
        if (at == 0) prefs(context).edit().putLong(r.title, System.currentTimeMillis()).apply()
        runCatching { File(context.filesDir, LAST).writeText(JSONObject().put("title", r.title).put("at", at).put("parts", JSONArray(r.parts)).toString()) }
    }

    fun over(context: Context) { File(context.filesDir, LAST).delete() }

    /** What was being read, from a little before the place where it stopped. */
    fun last(context: Context): Recital? = runCatching {
        val o = JSONObject(File(context.filesDir, LAST).readText())
        val parts = o.getJSONArray("parts").let { a -> (0 until a.length()).map(a::getString) }
        Recital(o.getString("title"), parts).again(o.getInt("at"))
    }.getOrNull()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("vela_stories", Context.MODE_PRIVATE)
}
