package com.wangzan101.mika.velahub.meds

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.core.reflex.MedReply
import com.wangzan101.mika.core.reflex.MedicineCare
import kotlinx.coroutines.delay

/**
 * "Nhắc thuốc biết hỏi lại": at the time, the screen comes on (also over the lock screen), Vela says which medicine and
 * asks whether it was taken. "Uống rồi" closes it (and tells family); "chưa" / "lát nữa" / no answer asks again in
 * [MedicineCare.ASK_AGAIN_MIN] minutes; after [MedicineCare.ROUNDS] rounds without a yes, family is told. Two huge
 * buttons do the same by touch.
 */
class MedReminderActivity : ComponentActivity() {
    private val app get() = application as MikaApp
    private var turn = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        show(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        show(intent)
    }

    private fun show(intent: Intent) {
        val plan = MedStore.find(this, intent.getStringExtra(MedAlarms.EXTRA_PLAN))
        // the daily alarm is used up: tomorrow's is set now, whatever happens next
        MedAlarms.rearm(this)
        if (plan == null) { finish(); return }
        val round = intent.getIntExtra(MedAlarms.EXTRA_ROUND, 0)
        val due = intent.getLongExtra(MedAlarms.EXTRA_DUE, System.currentTimeMillis())
        // an old screen brought back from recents must not ask again
        if (System.currentTimeMillis() - due > STALE_MS + round * MedicineCare.ASK_AGAIN_MIN * 60_000L) { finish(); return }
        MedStore.setPending(this, plan.id, due)
        shown = plan.id
        getSystemService(android.app.NotificationManager::class.java)?.cancel(MedAlarmReceiver.NOTE_ID)
        Log.i(TAG, "reminder ${plan.id} round $round")
        app.talk.lend()
        val mine = ++turn
        setContent { androidx.compose.runtime.key(mine) { Screen(plan, round, due) } }
    }

    override fun onStop() {
        super.onStop()
        if (isFinishing) app.talk.giveBack()
    }

    private fun buzz() {
        val v = getSystemService(android.os.Vibrator::class.java) ?: return
        runCatching { v.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 400, 250, 400), -1)) }
    }

    @Composable
    private fun Screen(plan: MedPlan, round: Int, due: Long) {
        var done by remember { mutableStateOf(false) }
        var listening by remember { mutableStateOf(false) }
        var said by remember { mutableStateOf<String?>(null) }
        val last = round >= MedicineCare.ROUNDS - 1

        suspend fun close(line: String) {
            said = line
            app.talk.hush()
            app.reflex.tell(line)
            delay(1_500)
            finish()
        }
        fun taken() { if (!done) { done = true; said = MedCare.taken(app, plan) } }
        fun later(notYet: Boolean): String {
            if (last) { MedCare.missed(app, plan, due); return MedicineCare.lastLine(plan.name) }
            MedAlarms.askAgain(app, plan.id, round + 1, due)
            return if (notYet) MedicineCare.notYetLine(plan.name) else MedicineCare.laterLine()
        }

        LaunchedEffect(Unit) {
            buzz()
            val lines = listOf(MedicineCare.question(plan.name, round), MedicineCare.ASK_AGAIN_LINE)
            for (line in lines) {
                if (done) break
                listening = true
                // the ear opens once Vela has finished: its own "uống chưa" heard back would read as "chưa"
                val heard = try {
                    app.talk.exchange(line, ANSWER_MS, cutIn = false, expects = listOf("uống rồi", "chưa uống", "lát nữa", "uống xong rồi"), settles = { MedicineCare.reply(it) == MedReply.Taken }) { MedicineCare.reply(it) != MedReply.Unclear }
                } finally { listening = false }
                if (done) break
                Log.i(TAG, "answer: ${heard?.let { MedicineCare.reply(it) } ?: "none"}")
                when (heard?.let(MedicineCare::reply)) {
                    MedReply.Taken -> { taken(); close(said.orEmpty()); return@LaunchedEffect }
                    MedReply.NotYet -> { done = true; close(later(notYet = true)); return@LaunchedEffect }
                    MedReply.Later -> { done = true; close(later(notYet = false)); return@LaunchedEffect }
                    else -> Unit
                }
            }
            if (done) return@LaunchedEffect
            // no answer: the phone may be in another room; ask again later, or tell family after the last round
            done = true
            val line = if (last) later(notYet = true) else {
                later(notYet = false)
                "Vela chưa nghe bác trả lời. ${MedicineCare.ASK_AGAIN_MIN} phút nữa Vela nhắc lại nhé."
            }
            close(line)
        }

        Column(
            Modifier.fillMaxSize().background(Ink).systemBarsPadding().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("GIỜ UỐNG THUỐC", color = Orange, fontSize = 30.sp, fontWeight = FontWeight.Black)
            Text(plan.name.replaceFirstChar { it.uppercase() }, color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black, lineHeight = 48.sp)
            Text(MedicineCare.spoken(plan.hour, plan.minute), color = Color(0xFFB8BCC6), fontSize = 26.sp)
            Text(
                said ?: "Uống xong bác nói «uống rồi». Chưa uống thì nói «lát nữa».",
                color = Color.White, fontSize = 25.sp, lineHeight = 34.sp, modifier = Modifier.weight(1f),
            )
            if (listening) Text("Vela đang nghe…", color = Orange, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            if (!done) {
                Big("ĐÃ UỐNG RỒI", Green) { taken(); app.talk.hush(); app.reflex.say(said.orEmpty()) ; window.decorView.postDelayed({ finish() }, 3_000) }
                Big("LÁT NỮA", Color(0xFF3A3F4B)) {
                    done = true; app.talk.hush()
                    val line = later(notYet = false); said = line; app.reflex.say(line)
                    window.decorView.postDelayed({ finish() }, 3_000)
                }
            }
        }
    }

    @Composable
    private fun Big(text: String, color: Color, onClick: () -> Unit) = Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = color),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp),
    ) { Text(text, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Black) }

    companion object {
        /** The plan whose reminder is on screen, so [MedAlarmReceiver] knows it opened. */
        @Volatile internal var shown: String? = null
        private const val TAG = "VelaMeds"
        private const val ANSWER_MS = 12_000L
        private const val STALE_MS = 30 * 60_000L
        private val Ink = Color(0xFF0B0D12)
        private val Orange = Color(0xFFF26A21)
        private val Green = Color(0xFF2E7D32)
    }
}
