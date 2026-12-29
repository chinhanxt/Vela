package com.wangzan101.mika.velahub.meds

import android.app.KeyguardManager
import android.os.PowerManager
import android.util.Log
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.core.reflex.MedSlot
import com.wangzan101.mika.core.reflex.MedicineCare
import com.wangzan101.mika.velahub.family.FamilyLog
import com.wangzan101.mika.velahub.family.NoticeHub
import com.wangzan101.mika.velahub.sos.EmergencyContacts
import com.wangzan101.mika.velahub.sos.EmergencyRun
import com.wangzan101.mika.velahub.zalo.ZaloDriver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What happens when a dose is taken, put off or missed: the same from the reminder screen and from a voice command. */
object MedCare {
    private const val TAG = "VelaMeds"

    /** New reminders for [name] at [slots]; the spoken confirmation. */
    fun add(app: MikaApp, name: String, slots: List<MedSlot>): String {
        if (slots.isEmpty()) return "Vela chưa biết giờ uống. Bác nói ví dụ: nhắc tôi uống thuốc huyết áp lúc 8 giờ tối."
        MedStore.add(app, name, slots)
        MedAlarms.rearm(app)
        FamilyLog.add(app, "med", "đặt nhắc $name lúc ${slots.joinToString { it.clock }}")
        return "Vâng. Mỗi ngày ${MedicineCare.spokenList(slots)}, Vela sẽ nói nhắc bác uống $name và hỏi lại bác đã uống chưa."
    }

    fun list(app: MikaApp): String {
        val plans = MedStore.plans(app)
        if (plans.isEmpty()) return "Bác chưa có lịch uống thuốc nào. Bác nói: nhắc tôi uống thuốc này, rồi đưa hộp thuốc cho Vela xem nhé."
        return "Lịch uống thuốc của bác: " + plans.groupBy { it.name }.entries.joinToString(". ") { (name, p) ->
            "$name lúc ${MedicineCare.spokenList(p.map { it.slot })}"
        } + "."
    }

    fun stop(app: MikaApp): String {
        val had = MedStore.plans(app).isNotEmpty()
        MedAlarms.cancelAll(app)
        MedStore.clear(app)
        return if (had) "Vâng, Vela đã tắt hết lịch nhắc uống thuốc." else "Bác chưa có lịch nhắc uống thuốc nào."
    }

    /** A dose taken: the waiting one if there is any, else just noted. */
    fun taken(app: MikaApp, plan: MedPlan?): String {
        val p = plan ?: MedStore.pending(app).keys.firstOrNull()
        if (p == null) {
            FamilyLog.add(app, "med", "tự báo đã uống thuốc")
            return "Vâng, Vela ghi lại là bác đã uống thuốc rồi."
        }
        MedStore.clearPending(app, p.id)
        MedAlarms.cancelAgain(app, p.id)
        FamilyLog.add(app, "med", "đã uống ${p.name}")
        Log.i(TAG, "taken: ${p.id}")
        if (MedStore.tellsTaken(app)) tellFamily(app, MedicineCare.familyTaken(owner(app), p.name, clock(System.currentTimeMillis())))
        return MedicineCare.takenLine(p.name)
    }

    /** No "uống rồi" after the last round: family is told so they can call. */
    fun missed(app: MikaApp, plan: MedPlan, due: Long) {
        MedStore.clearPending(app, plan.id)
        FamilyLog.add(app, "med", "chưa xác nhận uống ${plan.name}")
        Log.i(TAG, "missed: ${plan.id}")
        tellFamily(app, MedicineCare.familyMissed(owner(app), plan.name, clock(due)))
    }

    private fun owner(app: MikaApp) = EmergencyContacts.owner(app).ifBlank { "Bố/mẹ" }
    private fun clock(ms: Long) = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(ms))

    /**
     * To the first person on the family list, quietly when possible: the reply box of their last Zalo notification, then
     * Zalo itself when the phone is unlocked, then SMS. Waits a moment so the reminder screen has finished speaking.
     */
    fun tellFamily(app: MikaApp, text: String) {
        // while filming nobody is really messaged
        if (com.wangzan101.mika.voice.DemoFeed.on) return com.wangzan101.mika.voice.DemoFeed.log("would tell family: $text")
        val to = EmergencyContacts.effective(app).firstOrNull() ?: run { Log.i(TAG, "no family to tell"); return }
        app.appScope.launch {
            delay(SETTLE_MS)
            val zaloName = to.zaloName.ifBlank { to.name }
            val chat = NoticeHub.find(zaloName, gone = true) ?: NoticeHub.find(to.name, gone = true)
            if (chat != null && NoticeHub.answer(app, chat, text)) { Log.i(TAG, "told family in the notification"); return@launch }
            if (unlocked(app) && runCatching { ZaloDriver(app) { null }.sendNow(zaloName, to.phone, text) }.getOrDefault(false)) {
                Log.i(TAG, "told family in Zalo")
                // not left standing in a chat they did not open
                com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility.instance.value
                    ?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
                return@launch
            }
            if (EmergencyRun.smsNow(app, to.phone, text)) { Log.i(TAG, "told family by SMS"); return@launch }
            Log.i(TAG, "could not tell family")
        }
    }

    private fun unlocked(app: MikaApp): Boolean =
        app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false && app.getSystemService(PowerManager::class.java)?.isInteractive == true

    private const val SETTLE_MS = 3_500L
}
