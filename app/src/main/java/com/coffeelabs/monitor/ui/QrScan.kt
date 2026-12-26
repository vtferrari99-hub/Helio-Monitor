package com.coffeelabs.monitor.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.coffeelabs.monitor.guard.GlassesEyes
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** A câmera de trás mostrando numa TextureView. Tudo dentro de runCatching: se a câmera falhar, a tela só avisa. */
private class QrCamera {
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var thread: HandlerThread? = null
    private var surface: Surface? = null

    @SuppressLint("MissingPermission") // só é chamada depois de a permissão da câmera estar dada
    fun open(ctx: Context, texture: SurfaceTexture, onFail: (String) -> Unit) {
        runCatching {
            val mgr = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = mgr.cameraIdList.firstOrNull {
                mgr.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: error("sem câmera de trás")
            val t = HandlerThread("helio-qr").also { it.start(); thread = it }
            val handler = Handler(t.looper)
            texture.setDefaultBufferSize(1280, 960)
            val out = Surface(texture).also { surface = it }
            mgr.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) {
                    device = d
                    runCatching {
                        val req = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                        req.addTarget(out)
                        req.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        @Suppress("DEPRECATION")
                        d.createCaptureSession(listOf(out), object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) {
                                session = s
                                runCatching { s.setRepeatingRequest(req.build(), null, handler) }.onFailure { onFail("A câmera não começou a mostrar a imagem.") }
                            }
                            override fun onConfigureFailed(s: CameraCaptureSession) { onFail("A câmera não abriu.") }
                        }, handler)
                    }.onFailure { onFail("A câmera não abriu.") }
                }
                override fun onDisconnected(d: CameraDevice) { runCatching { d.close() }; device = null }
                override fun onError(d: CameraDevice, error: Int) { runCatching { d.close() }; device = null; onFail("A câmera deu erro. Feche outros apps que estejam usando a câmera.") }
            }, handler)
        }.onFailure { onFail("Não consegui abrir a câmera.") }
    }

    fun close() {
        runCatching { session?.close() }; session = null
        runCatching { device?.close() }; device = null
        runCatching { surface?.release() }; surface = null
        runCatching { thread?.quitSafely() }; thread = null
    }
}

/**
 * Leitor de QR pela câmera (1.11.2). A imagem fica só na tela e na memória: nada é gravado nem sai do celular.
 * Quando acha um QR, entrega o texto em [onRead] e para. Quem chama decide o que fazer com o texto.
 */
@Composable
fun QrScanner(onRead: (String) -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    var problem by remember { mutableStateOf<String?>(null) }
    val camera = remember { QrCamera() }
    val view = remember { arrayOfNulls<TextureView>(1) }
    DisposableEffect(Unit) { onDispose { camera.close(); view[0] = null } }

    // olha um quadro a cada 350 ms até achar um QR
    LaunchedEffect(allowed) {
        if (!allowed) return@LaunchedEffect
        while (true) {
            delay(350)
            val frame = runCatching { view[0]?.takeIf { it.isAvailable }?.getBitmap(720, 960) }.getOrNull() ?: continue
            val text = withContext(Dispatchers.Default) { runCatching { GlassesEyes.decodeQr(frame) }.getOrNull() }
            runCatching { frame.recycle() }
            if (text != null) { onRead(text); break }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!allowed) {
            Text("Para ler o QR, o Hélio precisa da câmera. A imagem não é gravada nem sai do celular.", style = T.small, color = p.muted)
            PrimaryButton("Liberar a câmera", Modifier.fillMaxWidth()) { runCatching { ask.launch(Manifest.permission.CAMERA) } }
        } else {
            AndroidView(
                modifier = Modifier.fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(14.dp)),
                factory = { c ->
                    TextureView(c).apply {
                        view[0] = this
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { camera.open(c, st) { problem = it } }
                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { camera.close(); return true }
                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                        }
                    }
                },
            )
            Text(problem ?: "Aponte para qualquer QR de pagamento. A imagem não é gravada.", style = T.small, color = if (problem != null) p.bad else p.muted)
        }
        GhostButton("Fechar a câmera", Modifier.fillMaxWidth(), onClick = onClose)
    }
}
