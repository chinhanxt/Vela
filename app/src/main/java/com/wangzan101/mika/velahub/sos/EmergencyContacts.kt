package com.wangzan101.mika.velahub.sos

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import com.wangzan101.mika.velahub.ui.VelaFamilyContactStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * Who Vela alerts in an emergency, in order. Kept on the phone only. When nothing was set up, the "Gọi nhanh người
 * thân" contact and then the phone's starred contacts are used, so the feature works on day one.
 */
object EmergencyContacts {
    private const val PREFS = "vela_sos"
    private const val KEY_LIST = "contacts"
    private const val KEY_OWNER = "owner"

    fun saved(context: Context): List<SosContact> {
        val raw = prefs(context).getString(KEY_LIST, null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                SosContact(o.optString("name"), o.optString("phone"), o.optString("zalo"))
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, list: List<SosContact>) {
        val a = JSONArray()
        EmergencyPlan.callOrder(list).forEach { a.put(JSONObject().put("name", it.name).put("phone", it.phone).put("zalo", it.zaloName)) }
        prefs(context).edit().putString(KEY_LIST, a.toString()).apply()
    }

    fun owner(context: Context): String = prefs(context).getString(KEY_OWNER, "").orEmpty()
    fun setOwner(context: Context, name: String) = prefs(context).edit().putString(KEY_OWNER, name.trim()).apply()

    /** The list actually used: saved ones, else the family quick-call contact, else starred contacts. */
    fun effective(context: Context): List<SosContact> {
        val mine = saved(context)
        if (mine.isNotEmpty()) return EmergencyPlan.callOrder(mine)
        val family = VelaFamilyContactStore.load(context)?.let { listOf(SosContact(it.name, it.phone)) }.orEmpty()
        return EmergencyPlan.callOrder(family + starred(context))
    }

    /** Starred ("Yêu thích") contacts with a number, most called first. */
    fun starred(context: Context): List<SosContact> {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val out = mutableListOf<SosContact>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.STARRED} = 1", null,
                "${ContactsContract.CommonDataKinds.Phone.TIMES_CONTACTED} DESC",
            )?.use { c -> while (c.moveToNext() && out.size < EmergencyPlan.MAX_CONTACTS * 2) out += SosContact(c.getString(0).orEmpty(), c.getString(1).orEmpty()) }
        }
        return out
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
