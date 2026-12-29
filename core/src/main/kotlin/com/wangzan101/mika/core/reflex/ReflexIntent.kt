package com.wangzan101.mika.core.reflex

/**
 * System 1 instant device reflex intents (< 50ms local execution without an LLM round-trip).
 * Multi-step or ambiguous utterances never produce a [ReflexIntent] and pass cleanly to System 2.
 */
sealed interface ReflexIntent {
    data object QueryTime : ReflexIntent
    data object QueryDate : ReflexIntent
    data object QueryBattery : ReflexIntent
    data object QueryNetwork : ReflexIntent

    data class SetTorch(val enable: Boolean, val toggle: Boolean = false) : ReflexIntent

    enum class VolumeAction { UP, DOWN, MAX, MUTE, UNMUTE, SET_PERCENT }
    data class AdjustVolume(val action: VolumeAction, val percent: Int? = null) : ReflexIntent

    enum class BrightnessAction { UP, DOWN, MAX, MIN, AUTO, SET_PERCENT }
    data class AdjustBrightness(val action: BrightnessAction, val percent: Int? = null) : ReflexIntent

    enum class SettingTarget {
        WIFI,
        BLUETOOTH,
        MOBILE_DATA,
        AIRPLANE,
        LOCATION,
        DND,
        AUTO_ROTATE,
        GENERAL_SETTINGS,
    }

    enum class ToggleOp { ON, OFF, OPEN_PANEL }
    data class ToggleSetting(val target: SettingTarget, val op: ToggleOp) : ReflexIntent

    data class OpenApp(val rawTarget: String, val normalizedTarget: String = rawTarget) : ReflexIntent

    data class SetAlarm(val hour24: Int, val minute: Int, val label: String? = null) : ReflexIntent
    data class SetTimer(val durationSeconds: Int, val label: String? = null) : ReflexIntent
    data object ShowAlarms : ReflexIntent

    data class QuickCall(val targetNameOrNumber: String, val directDialNumber: String? = null) : ReflexIntent

    data object ReadUnreadSms : ReflexIntent
    data object ReadNotifications : ReflexIntent

    enum class ControlCommand { STOP, CANCEL, RESUME }
    data class TaskControl(val command: ControlCommand) : ReflexIntent

    /** Screen navigation done through accessibility (global action or one swipe), no spoken reply. */
    enum class NavAction { BACK, HOME, RECENTS, SCROLL_UP, SCROLL_DOWN }
    data class Navigate(val action: NavAction) : ReflexIntent

    data class DirectAnswer(val answerVi: String, val category: String) : ReflexIntent

    /**
     * A sum worked out from a spoken sentence ([EverydaySums]): [spoken] is said, and with [show] (or while the calculator
     * is open) [keys] ("200000-3×45000") are pressed on the phone's calculator for everyone to see.
     */
    data class Calculate(val keys: String, val spoken: String, val show: Boolean) : ReflexIntent

    // Deep links: a multi-part request ("mở youtube tìm nhạc Sơn Tùng") done by one Android intent instead of an agent run.
    // Queries keep the user's (lower-cased) words with diacritics.

    /** Search YouTube for [query] (YouTube app, else the browser). */
    data class YouTubeSearch(val query: String) : ReflexIntent

    /** Play music matching [query] in the phone's player; an empty [query] means "play some music". */
    data class PlayMusic(val query: String) : ReflexIntent

    /** Find [place] on the map, or start directions to it when [directions]. */
    data class MapsQuery(val place: String, val directions: Boolean) : ReflexIntent

    /** Web search for [query]. */
    data class WebSearch(val query: String) : ReflexIntent

    /**
     * Open the Zalo chat with [target] (a contact name or a phone number). Done only when a number resolves; nothing is ever
     * dialled: for [call] the chat is opened and the user presses Zalo's own call button.
     */
    data class ZaloChat(val target: String, val call: Boolean, val video: Boolean = false) : ReflexIntent

    /** Transport control of whatever is playing (media keys). */
    enum class MediaAction { PAUSE, PLAY, NEXT, PREVIOUS }
    data class MediaControl(val action: MediaAction) : ReflexIntent

    /** "tin nhắn vừa rồi có phải lừa đảo không": run the offline scam check on the newest message, notification or copied text. */
    data class CheckScam(val source: ScamSource) : ReflexIntent

    /** Turn the call scam guard on or off ("bật chống lừa đảo"); [on] null asks whether it is on. */
    data class ScamGuard(val on: Boolean?) : ReflexIntent

    /** Weather read aloud: [place] null = where the phone is; [dayOffset] 0 = today, 1 = tomorrow. */
    data class Weather(val place: String?, val dayOffset: Int) : ReflexIntent

    /** Read the newest headlines aloud. */
    data object ReadNews : ReflexIntent

    /** Open the camera ready to shoot: a photo, a video, or a selfie with the front camera. */
    data class OpenCamera(val video: Boolean, val selfie: Boolean) : ReflexIntent

    /** An SMS to [target] (contact name or number) with [body] written in; empty [body] opens the conversation. */
    data class ComposeSms(val target: String, val body: String) : ReflexIntent

    /** Read the newest Zalo messages aloud: from [target] (a contact / chat name), or the newest chats when null. */
    data class ZaloRead(val target: String?) : ReflexIntent

    /** Send [body] to [target] on Zalo (read back to the user before it goes). */
    data class ZaloSend(val target: String, val body: String) : ReflexIntent

    /** "gửi đi": send the message Vela just wrote (only acts when a draft is waiting). */
    data object SendDraft : ReflexIntent

    /** "trả lời Nhân là mẹ ăn rồi": answer [target]'s last message (null = whoever wrote last), read back before it goes. */
    data class ReplyMessage(val target: String?, val body: String) : ReflexIntent

    /** "mở tin nhắn vừa rồi", "mở tin nhắn của Nhân": the chat itself, straight from its notification. */
    data class OpenMessage(val target: String?) : ReflexIntent

    /** "ai vừa nhắn tin": who wrote and what, over all messaging apps. */
    data object WhoWrote : ReflexIntent

    /** "xoá hết thông báo". */
    data object ClearNotifications : ReflexIntent

    /** "tìm nồi cơm trên shopee": the app's own search page. */
    data class AppSearch(val app: SearchApp, val query: String) : ReflexIntent

    /** "bấm vào Gửi": press what carries that label in the app on the screen. */
    data class ScreenTap(val label: String) : ReflexIntent

    /** "gõ chữ xin chào": write it into the box the cursor is in. */
    data class TypeText(val text: String) : ReflexIntent

    /** "đọc màn hình": read aloud what the app in front shows. */
    data object ReadScreen : ReflexIntent
    data object LockScreen : ReflexIntent
    data object TakeScreenshot : ReflexIntent
    data object StorageLeft : ReflexIntent
    data object OpenLastPhoto : ReflexIntent
    data class RingerMode(val mode: Ringer) : ReflexIntent

    /** "hôm nay âm lịch ngày mấy": [dayOffset] 0 today, 1 tomorrow. */
    data class LunarDate(val dayOffset: Int) : ReflexIntent

    /** "nhìn giúp tôi", "thuốc này là thuốc gì", "giấy này là giấy gì": photograph something and explain it aloud. */
    data class LookHelp(val mode: LookMode, val question: String) : ReflexIntent

    /**
     * "cứu tôi", "tôi bị ngã": call and message the emergency contacts with the phone's location. [explicit] is a call
     * for help ("cứu", "SOS", "có cháy"); otherwise the person only said they are unwell ("mệt quá", "đau ngực") and Vela
     * asks first, calling when they say yes or cannot answer.
     */
    data class Emergency(val reason: String, val explicit: Boolean = true) : ReflexIntent

    /**
     * "gọi con", "gọi cho con gái", "gọi thằng Tuấn gấp": call family down the list until someone answers. [who] is the
     * person named (null = whoever is first); [urgent] when "gấp": then nobody answering means a message with the location.
     */
    data class CallFamily(val who: String?, val urgent: Boolean) : ReflexIntent

    /**
     * Medicine reminders that speak, ask back and tell family. [MedicineRemind] with a time ("nhắc tôi uống thuốc huyết áp
     * lúc 8 giờ tối"); [MedicineFromPhoto] reads the box or prescription ("nhắc tôi uống thuốc này", or no time said).
     */
    data class MedicineRemind(val hour24: Int, val minute: Int, val name: String) : ReflexIntent
    data object MedicineFromPhoto : ReflexIntent
    /** "lịch uống thuốc của tôi": the reminders read aloud. */
    data object MedicineList : ReflexIntent
    /** "tắt nhắc uống thuốc": all medicine reminders removed. */
    data object MedicineStop : ReflexIntent
    /** "tôi uống thuốc rồi": noted, and a reminder still waiting for an answer is closed. */
    data object MedicineTaken : ReflexIntent
}

enum class Ringer { Normal, Vibrate, Silent }

enum class SearchApp { Shopee, Lazada, Tiki, TikTok, Facebook, ZingMp3, PlayStore }

/** What the user wants explained in a photo; picks the instructions given to the vision model. */
enum class LookMode {
    General, ReadText, Medicine, Document, Bill, Money, QrCode, Expiry, Food, Appliance, Sign, Clothes, Plant, Skin, Scene,
}

/** Result of executing or routing a System 1 reflex candidate. */
enum class ScamSource { LastMessage, LastNotification, Clipboard }

sealed interface ReflexOutcome {
    data class Handled(
        val spokenReply: String,
        val displayReply: String = spokenReply,
        val actionTag: String,
    ) : ReflexOutcome

    data object PassToSystem2 : ReflexOutcome
}

/** Platform execution port for [ReflexIntent]. */
fun interface ReflexPort {
    suspend fun execute(intent: ReflexIntent): ReflexOutcome
}
