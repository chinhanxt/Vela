package com.wangzan101.mika.velahub.orb

import android.content.Context
import android.view.Gravity
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.mika.R
import com.wangzan101.mika.cap.phone.a11y.OverlayPlacement
import com.wangzan101.mika.cap.phone.a11y.OverlayWindow
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility

/**
 * A small orange pill at the top of the screen while Vela listens over another app, so the person knows the microphone is
 * open. It takes no touches. Without the accessibility service there is nowhere to draw it and nothing happens. Main thread.
 */
internal object ListeningPill {
    private var window: OverlayWindow? = null

    fun show(context: Context) {
        if (window?.isOpen == true) return
        val service = ScreenAccessibility.instance.value ?: return
        val host = service.overlays()
        val top = runCatching { host.area().insetTop }.getOrDefault(0) + (TOP_DP * context.resources.displayMetrics.density).toInt()
        window = host.open(OverlayPlacement(Gravity.TOP or Gravity.CENTER_HORIZONTAL, y = top), touchable = false) { Pill() }
    }

    /** The pill while it is on screen (main thread), so screenshots for the agent can leave it out. */
    val shown: OverlayWindow? get() = window?.takeIf { it.isOpen }

    fun hide() {
        window?.close()
        window = null
    }

    private const val TOP_DP = 8
}

private val PillOrange = Color(0xFFFF5A1F)

@Composable
private fun Pill() {
    val breath by rememberInfiniteTransition(label = "listening").animateFloat(
        initialValue = .35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "dot",
    )
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(PillOrange).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(8.dp).graphicsLayer { alpha = breath; scaleX = .7f + .3f * breath; scaleY = .7f + .3f * breath }
                .clip(CircleShape).background(Color.White),
        )
        Text(stringResource(R.string.vela_listening), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}
