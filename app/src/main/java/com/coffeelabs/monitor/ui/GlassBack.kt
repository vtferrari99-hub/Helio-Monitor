package com.coffeelabs.monitor.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.WindowManager
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.theme.ThemeNow
import com.coffeelabs.monitor.ui.theme.Helio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * O vidro (2.10.0): o que fica atrás das Configurações aparece desfocado por baixo delas.
 *
 * Para não pesar (120 Hz), nada é desfocado a cada quadro: o Hélio tira uma cópia bem pequena da própria tela
 * ([GlassLogic.SMALL_SIDE] pontos no lado maior), desfoca essa cópia uma vez ([GlassLogic.frost]) e só estica ela na
 * hora de desenhar. A cópia é refeita quando o que está atrás muda (o fundo, as cores, o alerta).
 *
 * Segurança: a cópia fica só na memória, é pequena e desfocada demais para ler qualquer coisa, e some ao fechar. Com
 * uma tela protegida aberta atrás (Gavetas, Wallet), nenhuma cópia é tirada e o vidro vira um painel sólido.
 */
internal object GlassBack {
    /** A cópia desfocada; null = ainda não tem (ou não pode ter): o vidro fica sólido. */
    var image by mutableStateOf<ImageBitmap?>(null)
        private set

    /** Onde a tela copiada fica, em pontos da tela, e o tamanho dela. */
    var left = 0
        private set
    var top = 0
        private set
    var wide = 0
        private set
    var tall = 0
        private set

    fun clear() { image = null }

    /** Tira a cópia da janela do Hélio (sem as Configurações, que ficam em outra janela) e desfoca. */
    suspend fun refresh(activity: Activity?) {
        val window = activity?.window ?: return
        // tela protegida atrás: sem cópia
        if (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) { image = null; return }
        val decor = window.peekDecorView() ?: return
        val w = decor.width
        val h = decor.height
        if (w <= 0 || h <= 0) return
        val at = IntArray(2)
        decor.getLocationOnScreen(at)
        val (sw, sh) = GlassLogic.small(w, h)
        val bmp = try { Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888) } catch (e: OutOfMemoryError) { return }
        val ok = suspendCancellableCoroutine<Boolean> { cont ->
            try {
                PixelCopy.request(window, bmp, { result -> if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
            } catch (e: Exception) {
                // janela sem desenho ainda
                if (cont.isActive) cont.resume(false)
            }
        }
        if (!ok) return
        withContext(Dispatchers.Default) {
            val px = IntArray(sw * sh)
            bmp.getPixels(px, 0, sw, 0, 0, sw, sh)
            GlassLogic.frost(px, sw, sh)
            bmp.setPixels(px, 0, sw, 0, 0, sw, sh)
        }
        left = at[0]; top = at[1]; wide = w; tall = h
        image = bmp.asImageBitmap()
    }
}

/** As cores do vidro: escuro à noite e no anoitecer, claro de dia. Sempre degradês de duas cores. */
internal object GlassLook {
    private val night get() = ThemeNow.night
    val tintTop get() = if (night) Color(0x752C3248) else Color(0xB8FFFFFF)
    val tintBase get() = if (night) Color(0x9E0E101A) else Color(0xD1EEF3FA)
    /** Sem cópia para mostrar: o painel de sempre, quase sólido. */
    val solid get() = Depth.panel.copy(alpha = 0.96f)
    val edge get() = if (night) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.9f)
    val line get() = if (night) Color.White.copy(alpha = 0.30f) else Color.White
    val tileTop get() = if (night) Color.White.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.86f)
    val tileBase get() = if (night) Color.White.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.6f)
    val tileEdge get() = if (night) Color.White.copy(alpha = 0.13f) else Color(0xFFC8D3E3)
    val tileLine get() = if (night) Color.White.copy(alpha = 0.22f) else Color.White
    val shade get() = if (night) 0.10f else 0.05f
    /** Com risco no aparelho, a borda do vidro fica vermelha (o alerta não some atrás das Configurações). */
    val alarmEdge = Color(0xFFFF4D4D)
}

/**
 * O fundo de vidro: a cópia desfocada da tela de trás, alinhada com a tela, com a cor do vidro por cima, um fio de luz
 * no alto e a borda. [alarm] = borda vermelha. Sem cópia, um painel quase sólido.
 */
@Composable
internal fun Modifier.glass(corner: Dp, alarm: Boolean = false): Modifier {
    val view = LocalView.current
    val at = remember { IntArray(2) }
    var pos by remember { mutableStateOf(IntOffset.Zero) }
    val shape = RoundedCornerShape(corner)
    return this
        .onGloballyPositioned { c ->
            val p = c.positionInRoot()
            view.getLocationOnScreen(at)
            val now = IntOffset(at[0] + p.x.roundToInt(), at[1] + p.y.roundToInt())
            if (now != pos) pos = now
        }
        .clip(shape)
        .drawBehind {
            val img = GlassBack.image
            if (img != null && GlassBack.wide > 0 && GlassBack.tall > 0) {
                drawImage(
                    img, dstOffset = IntOffset(GlassBack.left - pos.x, GlassBack.top - pos.y),
                    dstSize = IntSize(GlassBack.wide, GlassBack.tall), filterQuality = FilterQuality.High,
                )
                drawRect(Brush.verticalGradient(listOf(GlassLook.tintTop, GlassLook.tintBase)))
            } else drawRect(GlassLook.solid)
        }
        .drawWithContent {
            drawContent()
            val inset = corner.toPx()
            if (size.width > inset * 2f) drawLine(GlassLook.line, Offset(inset, 1.dp.toPx()), Offset(size.width - inset, 1.dp.toPx()), strokeWidth = 1.dp.toPx())
        }
        .border(if (alarm) 2.dp else 1.dp, if (alarm) GlassLook.alarmEdge else GlassLook.edge, shape)
}

/**
 * Uma placa de vidro (item da lista): meio transparente, com relevo. A sombra é desenhada só por fora da placa, para
 * não escurecer o vidro por dentro. [picked] = o item escolhido (na cor do Hélio).
 */
internal fun Modifier.glassTile(corner: Dp, picked: Boolean = false): Modifier {
    val shape = RoundedCornerShape(corner)
    return this
        .drawWithCache {
            val r = corner.toPx()
            val path = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r))) }
            // 1.3.2: um retângulo só, desfocado; antes eram 3 camadas, e dava para ver a linha de cada uma
            val step = 2.dp.toPx()
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                maskFilter = android.graphics.BlurMaskFilter(ShadeLogic.blurRadius(step * 0.8f), android.graphics.BlurMaskFilter.Blur.NORMAL)
            }
            onDrawBehind {
                val s = ShadeLogic.tile(size.width, size.height, r, step, GlassLook.shade)
                paint.color = Color.Black.copy(alpha = s.alpha).toArgb()
                clipPath(path, ClipOp.Difference) {
                    drawIntoCanvas { it.nativeCanvas.drawRoundRect(s.left, s.top, s.right, s.bottom, s.corner, s.corner, paint) }
                }
            }
        }
        .clip(shape)
        .drawBehind {
            if (picked) drawRect(Brush.verticalGradient(listOf(Helio.glow.copy(alpha = 0.46f), Helio.glow.copy(alpha = 0.26f))))
            else drawRect(Brush.verticalGradient(listOf(GlassLook.tileTop, GlassLook.tileBase)))
        }
        .border(1.dp, if (picked) Helio.glow.copy(alpha = 0.7f) else GlassLook.tileEdge, shape)
        .drawWithContent {
            drawContent()
            val inset = corner.toPx() * 0.7f
            if (size.width > inset * 2f) drawLine(GlassLook.tileLine, Offset(inset, 1.5.dp.toPx()), Offset(size.width - inset, 1.5.dp.toPx()), strokeWidth = 1.dp.toPx())
        }
}
