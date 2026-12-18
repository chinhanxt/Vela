package com.wangzan101.mika.setup

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * 「Cho phép Vela」一页列的全部权限:一页、一个「同意」键。
 * 系统权限一次性申请(系统仍会一类一类弹窗,这改不了);无障碍(操作手机)只能在系统设置里手动打开,最后再带过去。
 * 后台定位、健康数据这类要单独说明的不放进来,用到时各自再问。
 */
object VelaPermissions {
    enum class Item { Mic, Notifications, Phone, Contacts, CallLog, Sms, Camera, Location, Calendar, Media }

    /** [item] 在系统版本 [sdk] 上要申请的系统权限;空表示这个版本不用申请。 */
    fun permissions(item: Item, sdk: Int): List<String> = when (item) {
        Item.Mic -> listOf(Manifest.permission.RECORD_AUDIO)
        Item.Notifications -> if (sdk >= Build.VERSION_CODES.TIRAMISU) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
        Item.Phone -> listOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE)
        Item.Contacts -> listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
        Item.CallLog -> listOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG)
        Item.Sms -> listOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS)
        Item.Camera -> listOf(Manifest.permission.CAMERA)
        Item.Location -> listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        Item.Calendar -> listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        Item.Media -> if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        } else listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** 这个版本上要列出来的项。 */
    fun items(sdk: Int): List<Item> = Item.entries.filter { permissions(it, sdk).isNotEmpty() }

    /** 一项算「已允许」:它的权限都给了。 */
    fun granted(item: Item, sdk: Int, has: (String) -> Boolean): Boolean = permissions(item, sdk).all(has)

    /** 还没给的系统权限,按列表顺序、不重复。 */
    fun missing(sdk: Int, has: (String) -> Boolean): List<String> =
        items(sdk).flatMap { permissions(it, sdk) }.filterNot(has).distinct()

    /**
     * 按「同意」时怎么做:还有能弹窗问的就弹窗;剩下的都是选过「不再询问」的(问过、系统也不再给说明机会),
     * 弹窗会直接被系统拒掉,只能去应用信息页里手动开。
     */
    sealed interface Next {
        data class Ask(val permissions: List<String>) : Next
        data object OpenAppInfo : Next
        data object Nothing : Next
    }

    fun next(missing: List<String>, askedBefore: Set<String>, canExplain: (String) -> Boolean): Next = when {
        missing.isEmpty() -> Next.Nothing
        missing.all { it in askedBefore && !canExplain(it) } -> Next.OpenAppInfo
        else -> Next.Ask(missing)
    }

    fun has(context: Context): (String) -> Boolean = { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
}

/** 问过哪些权限、这一页有没有自动弹过;存在本机。 */
class VelaPermissionsState(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("vela_permissions", Context.MODE_PRIVATE)

    fun askedBefore(): Set<String> = prefs.getStringSet(ASKED, emptySet()).orEmpty()

    fun markAsked(permissions: Collection<String>) {
        prefs.edit().putStringSet(ASKED, askedBefore() + permissions).apply()
    }

    /** 第一次打开时自动弹一次这一页;之后只从设置里进。 */
    fun shown(): Boolean = prefs.getBoolean(SHOWN, false)

    fun markShown() {
        prefs.edit().putBoolean(SHOWN, true).apply()
    }

    private companion object {
        const val ASKED = "asked"
        const val SHOWN = "shown"
    }
}
