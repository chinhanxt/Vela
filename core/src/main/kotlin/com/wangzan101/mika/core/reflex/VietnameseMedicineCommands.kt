package com.wangzan101.mika.core.reflex

/**
 * "Nhắc thuốc biết hỏi lại" by voice: reminders from the box ("nhắc tôi uống thuốc này"), the list, turning them off and
 * "tôi uống thuốc rồi". A reminder with a time ("nhắc tôi uống thuốc lúc 8 giờ tối") comes from the everyday reminder
 * patterns and is turned into [ReflexIntent.MedicineRemind] by [medicine].
 */
internal object VietnameseMedicineCommands {
    private const val WHO = """(?:toi|tui|minh|bac|ba|ong|me|bo|con|em|chau)"""
    private const val TAIL = """(?:\s+(?:di|nhe|nha|nhen|giup|dum|ho|voi|giup toi|dum toi|ho toi|cho toi|ngay|nay|cai))*"""
    private const val CALL = """(?:vela\s+(?:oi\s+)?)?"""

    private val STOP = Regex(
        """^$CALL(?:tat|xoa|huy|bo|ngung|dung|thoi)\s+(?:het\s+)?(?:cac\s+)?(?:lich\s+)?(?:nhac\s+)?(?:nho\s+)?(?:lich\s+)?(?:uong\s+)?thuoc(?:\s+(?:nua|het|di|nhe|nha|giup|giup toi))*$""",
    )
    private val LIST = Regex(
        """^$CALL(?:(?:cho\s+$WHO\s+)?(?:xem|nghe|doc)\s+)?(?:lich|gio)\s+(?:nhac\s+)?uong\s+thuoc(?:\s+(?:cua\s+$WHO|the nao|nhu the nao|ra sao|co gi|nao|hom nay|ngay mai))*$|""" +
            """^$CALL(?:$WHO\s+)?(?:co|dang co)\s+(?:nhung\s+|may\s+|cac\s+)?(?:lich|loi nhac|nhac)\s+(?:nhac\s+)?(?:uong\s+)?thuoc\s+nao(?:\s+(?:khong|vay|the))*$|""" +
            """^$CALL(?:may gio|luc nao|khi nao)\s+(?:$WHO\s+)?(?:phai\s+)?uong\s+thuoc(?:\s+(?:vay|the|nhi|ha))*$""",
    )
    private val TAKEN = Regex(
        """^$CALL(?:$WHO\s+)?(?:da\s+|vua\s+|moi\s+)?uong\s+thuoc(?:\s+\S+){0,3}?\s+(?:roi|xong|xong roi)(?:\s+(?:nhe|nha|do|day|a))*$""",
    )
    private val FROM_PHOTO = Regex(
        """^$CALL(?:hay\s+)?(?:nhac|nho nhac|dat lich|dat nhac|lap lich|len lich|cai lich|dat gio)(?:\s+(?:nho|lich|nhac))*(?:\s+$WHO)?\s+(?:uong\s+)?thuoc""" +
            """(?:\s+(?:nay|theo\s+(?:cai\s+)?(?:hop|don|vi|toa|giay)(?:\s+thuoc)?(?:\s+nay)?|theo don|theo toa))?$TAIL$""",
    )

    fun match(ascii: String): ReflexIntent? = when {
        STOP.matches(ascii) -> ReflexIntent.MedicineStop
        LIST.matches(ascii) -> ReflexIntent.MedicineList
        TAKEN.matches(ascii) -> ReflexIntent.MedicineTaken
        FROM_PHOTO.matches(ascii) -> ReflexIntent.MedicineFromPhoto
        else -> null
    }

    /** An alarm or reminder for a medicine becomes a medicine reminder that asks back. */
    fun medicine(intent: ReflexIntent?): ReflexIntent? =
        if (intent is ReflexIntent.SetAlarm && MedicineCare.isMedicine(intent.label)) {
            ReflexIntent.MedicineRemind(intent.hour24, intent.minute, MedicineCare.name(intent.label))
        } else {
            intent
        }
}
