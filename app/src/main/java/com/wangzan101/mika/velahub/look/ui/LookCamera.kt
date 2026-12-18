package com.wangzan101.mika.velahub.look.ui

import android.net.Uri
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.LifecycleOwner
import java.io.File

/**
 * Vela's own viewfinder: touching it anywhere takes the photo, with no "OK / Thử lại" step after it (the phone's camera
 * app asks for one, which someone who cannot read gets stuck on). The flash fires by itself in the dark.
 */
internal class LookCamera(private val activity: LookActivity) {
    private val controller = LifecycleCameraController(activity).apply {
        setEnabledUseCases(CameraController.IMAGE_CAPTURE)
        cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
        imageCaptureFlashMode = ImageCapture.FLASH_MODE_AUTO
    }
    private var shooting by mutableStateOf(false)

    fun shoot(file: File, done: (Uri?) -> Unit) {
        if (shooting) return
        shooting = true
        val into = ImageCapture.OutputFileOptions.Builder(file).build()
        runCatching {
            controller.takePicture(into, activity.mainExecutor, object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(saved: ImageCapture.OutputFileResults) { shooting = false; done(activity.shareable(file)) }
                override fun onError(e: ImageCaptureException) { shooting = false; done(null) }
            })
        }.onFailure { shooting = false; done(null) }
    }

    @Composable
    fun Viewfinder(modifier: Modifier, onTouch: () -> Unit) {
        DisposableEffect(Unit) {
            runCatching { controller.bindToLifecycle(activity as LifecycleOwner) }
            onDispose { controller.unbind() }
        }
        Box(
            modifier.clip(RoundedCornerShape(22.dp)).background(Color.Black)
                .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Chụp ảnh", onClick = onTouch),
            contentAlignment = Alignment.BottomCenter,
        ) {
            AndroidView({ c ->
                PreviewView(c).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    // the whole photo is shown, so what is seen is what is sent
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                    controller = this@LookCamera.controller
                    // the box takes the touch: here it would only refocus
                    setOnTouchListener { _, _ -> false }
                    isClickable = false
                }
            }, Modifier.fillMaxSize())
            // PreviewView would keep the touch for focusing; this sheet above it takes the photo instead
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Chụp ảnh", onClick = onTouch))
            Box(Modifier.padding(bottom = 18.dp).size(92.dp).border(6.dp, Color.White, CircleShape).padding(12.dp)
                .background(if (shooting) Color.Gray else Color.White, CircleShape))
            Text(
                if (shooting) "Giữ yên…" else "Chạm vào đây để chụp", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp).background(Color(0xB0000000), RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}
