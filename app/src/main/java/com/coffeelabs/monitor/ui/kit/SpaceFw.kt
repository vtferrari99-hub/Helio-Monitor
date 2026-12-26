package com.coffeelabs.monitor.ui.kit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.coffeelabs.monitor.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * As imagens do fundo do Firewall (2.3.0). [closed] = a borda da Terra com o sol nascendo (tela estreita);
 * [sky] = só a nebulosa (tela larga); [globe] = o desenho da Terra na placa de vídeo (Android 13 ou mais novo; sem ele, a
 * tela larga mostra a imagem da tela estreita).
 */
class SpaceFwArt(val closed: ImageBitmap, val sky: ImageBitmap?, val globe: GlobeShader?)

/** As imagens ficam guardadas enquanto o Hélio estiver aberto: entrar e sair do Firewall não lê tudo de novo. */
private object SpaceFwCache {
    @Volatile var art: SpaceFwArt? = null
    @Volatile var lastWide: Boolean? = null
}

/** Lembra se a tela era larga, para saber quando o Fold acabou de abrir (sobrevive à tela ser recriada). */
object SpaceFwFold {
    /** Troca o valor guardado e diz se isso foi abrir o Fold (de estreita para larga). */
    fun opened(wide: Boolean): Boolean {
        val was = SpaceFwCache.lastWide
        SpaceFwCache.lastWide = wide
        return wide && was == false
    }
}

/** Lê as imagens só quando o Firewall aparece pela primeira vez ([active]), fora da linha da tela. */
@Composable
internal fun rememberSpaceFw(active: Boolean): State<SpaceFwArt?> {
    val ctx = LocalContext.current.applicationContext
    return produceState(SpaceFwCache.art, active) {
        if (!active || value != null) return@produceState
        value = withContext(Dispatchers.IO) { runCatching { load(ctx) }.getOrNull() }?.also { SpaceFwCache.art = it }
    }
}

private fun load(ctx: Context): SpaceFwArt {
    val full = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
    val light = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
    val closed = BitmapFactory.decodeResource(ctx.resources, R.drawable.fw_espaco, full).asImageBitmap()
    val sky = runCatching { BitmapFactory.decodeResource(ctx.resources, R.drawable.fw_espaco_aberto, full).asImageBitmap() }.getOrNull()
    val globe = if (Build.VERSION.SDK_INT >= 33 && sky != null) runCatching {
        GlobeShader(
            BitmapFactory.decodeResource(ctx.resources, R.drawable.terra_dia, light),
            BitmapFactory.decodeResource(ctx.resources, R.drawable.terra_extra, light),
            ctx.assets.open("earth/noite.webp").use { BitmapFactory.decodeStream(it, null, light) } ?: error("sem o mapa da noite"),
        )
    }.onFailure { android.util.Log.w("HelioTerra", "globo sem placa de vídeo: ${it.message}") }.getOrNull() else null
    return SpaceFwArt(closed, sky, globe)
}

/**
 * A Terra desenhada na placa de vídeo, a cada quadro: um satélite parado olhando o planeta, o mapa da NASA por baixo,
 * nuvens desenhadas por cima, o lado do sol e o da noite na hora de agora, as luzes das cidades (NASA) no escuro e a borda da
 * atmosfera em laranja.
 */
class GlobeShader(day: Bitmap, extra: Bitmap, night: Bitmap) {
    private val shader: RuntimeShader
    private val brush: ShaderBrush

    init {
        if (Build.VERSION.SDK_INT < 33) error("precisa do Android 13")
        shader = RuntimeShader(SRC)
        // 2.5.0: leitura com filtro (sem ele, cada ponto do mapa virava um quadradinho na tela aberta do Fold)
        fun img(b: Bitmap) = BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        shader.setInputShader("day", img(day))
        shader.setInputShader("extra", img(extra))
        shader.setInputShader("lights", img(night))
        shader.setFloatUniform("uLightSize", night.width.toFloat(), night.height.toFloat())
        shader.setFloatUniform("uDaySize", day.width.toFloat(), day.height.toFloat())
        shader.setFloatUniform("uExtraSize", extra.width.toFloat(), extra.height.toFloat())
        val (fwd, right, up) = SpaceFwLogic.basis()
        shader.setFloatUniform("uFwd", fwd[0], fwd[1], fwd[2])
        shader.setFloatUniform("uRight", right[0], right[1], right[2])
        shader.setFloatUniform("uUp", up[0], up[1], up[2])
        shader.setFloatUniform("uDist", SpaceFwLogic.DIST.toFloat())
        brush = ShaderBrush(shader)
    }

    /** Desenha a Terra com centro [c] e raio [r] (px), com o sol e as nuvens da hora [nowMs]. */
    fun draw(scope: DrawScope, c: Offset, r: Float, nowMs: Long, alpha: Float) {
        if (Build.VERSION.SDK_INT < 33) return
        val (lat, lon) = SpaceFwLogic.subsolar(nowMs)
        val sun = SpaceFwLogic.vec(lat, lon)
        shader.setFloatUniform("uC", c.x, c.y)
        shader.setFloatUniform("uR", r)
        shader.setFloatUniform("uPx", scope.size.width / 1080f)
        shader.setFloatUniform("uSun", sun[0], sun[1], sun[2])
        shader.setFloatUniform("uDrift", SpaceFwLogic.cloudDrift(nowMs))
        scope.drawRect(brush, alpha = alpha.coerceIn(0f, 1f))
    }

    companion object {
        private const val SRC = """
uniform shader day;
uniform shader extra;
uniform shader lights;
uniform float2 uLightSize;
uniform float2 uDaySize;
uniform float2 uExtraSize;
uniform float2 uC;
uniform float uR;
uniform float uPx;
uniform float3 uFwd;
uniform float3 uRight;
uniform float3 uUp;
uniform float3 uSun;
uniform float uDist;
uniform float uDrift;

float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
float3 tone(float3 v) { v = 1.0 - exp(-v * 1.35); return pow(clamp(v, 0.0, 1.0), float3(1.0 / 1.08)); }

half4 main(float2 fc) {
    float2 s = (fc - uC) / uR;
    s.y = -s.y;
    float t = tan(asin(1.0 / uDist));
    float3 dir = normalize(uFwd + s.x * t * uRight + s.y * t * uUp);
    float3 cam = -uFwd * uDist;
    float b = dot(cam, dir);
    float disc = b * b - (uDist * uDist - 1.0);
    if (disc <= 0.0) {
        // fora da Terra: só o brilho laranja da atmosfera, somado ao céu (alfa 0 = soma)
        float rr = length(s);
        float h = max(rr - 1.0, 0.0) * uR / uPx;
        float a1 = exp(-h / 4.0);
        float a2 = exp(-h / 16.0);
        float a3 = exp(-h / 70.0);
        float2 sp = float2(dot(uSun, uRight), dot(uSun, uUp));
        float ang = dot(s, sp) / max(0.001, rr) / max(0.001, length(sp));
        float lit = 0.25 + 0.75 * clamp(0.5 + 0.5 * ang, 0.0, 1.0);
        float3 glow = lit * float3(0.85 * a1 + 0.40 * a2 + 0.12 * a3, 0.48 * a1 + 0.16 * a2 + 0.03 * a3, 0.18 * a1 + 0.04 * a2 + 0.01 * a3);
        return half4(half3(tone(glow)), 0.0);
    }
    float3 p = cam + dir * (-b - sqrt(disc));
    float lat = asin(clamp(p.z, -1.0, 1.0));
    float lon = atan(p.y, p.x);
    float u = lon / 6.2831853 + 0.5;
    float v = 0.5 - lat / 3.14159265;
    float3 c = pow(float3(day.eval(float2(u, v) * uDaySize).rgb), float3(2.2));
    float3 ex = float3(extra.eval(float2(u, v) * uExtraSize).rgb);
    float cly = float(extra.eval(float2(fract(u + uDrift), v) * uExtraSize).r);
    float ndl = dot(p, uSun);
    float view = -dot(p, dir);
    float dayLit = ss(-0.08, 0.18, ndl);
    float lit = max(ndl, 0.0) * 0.9 + 0.1 * dayLit;
    float3 surf = mix(c, float3(0.92, 0.92, 0.95), cly);
    float dusk = ss(-0.12, 0.0, ndl) * (1.0 - ss(0.0, 0.16, ndl));
    float3 col = lit * surf * 2.0 + dusk * float3(0.35, 0.12, 0.03);
    float night = 1.0 - ss(-0.12, 0.02, ndl);
    // 2.5.0: as luzes das cidades de verdade (NASA Black Marble), no lugar das desenhadas
    float3 nm = pow(float3(lights.eval(float2(u, v) * uLightSize).rgb), float3(2.1));
    col += nm * (1.0 - 0.8 * cly) * night * float3(3.4, 2.2, 1.2) + night * float3(0.004, 0.007, 0.016);
    float rim = pow(1.0 - view, 9.0);
    float sunside = clamp(0.3 + 0.7 * ss(-0.3, 0.4, ndl), 0.0, 1.0);
    col += rim * sunside * float3(0.55, 0.26, 0.07);
    return half4(half3(tone(col)), 1.0);
}
"""
    }
}

/** Desenha [img] cobrindo o retângulo [dst] (corta as sobras, sem esticar). [dx], [dy] = deslocamento em px. */
private fun DrawScope.drawCover(img: ImageBitmap, topLeft: Offset, dst: Size, alpha: Float, dx: Float = 0f, dy: Float = 0f) {
    if (alpha <= 0.003f || dst.width <= 0f || dst.height <= 0f) return
    val scale = maxOf(dst.width / img.width, dst.height / img.height)
    val sw = (dst.width / scale).roundToInt().coerceIn(1, img.width)
    val sh = (dst.height / scale).roundToInt().coerceIn(1, img.height)
    val sx = ((img.width - sw) / 2f - dx / scale).roundToInt().coerceIn(0, img.width - sw)
    val sy = ((img.height - sh) / 2f - dy / scale).roundToInt().coerceIn(0, img.height - sh)
    drawImage(
        img, IntOffset(sx, sy), IntSize(sw, sh),
        IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()), IntSize(dst.width.roundToInt(), dst.height.roundToInt()),
        alpha = alpha.coerceIn(0f, 1f), filterQuality = FilterQuality.Medium,
    )
}

/** Onde o sol da imagem estreita cai na tela, com a imagem cobrindo [dst] a partir de [topLeft]. */
private fun sunOnScreen(img: ImageBitmap, topLeft: Offset, dst: Size): Offset {
    val scale = maxOf(dst.width / img.width, dst.height / img.height)
    val ox = (dst.width - img.width * scale) / 2f
    val oy = (dst.height - img.height * scale) / 2f
    return Offset(topLeft.x + ox + SpaceFwLogic.SUN_X * img.width * scale, topLeft.y + oy + SpaceFwLogic.SUN_Y * img.height * scale)
}

/** A tela estreita: a borda da Terra, com o brilho do sol respirando em cima dele. */
private fun DrawScope.drawClosed(art: SpaceFwArt, topLeft: Offset, dst: Size, alpha: Float, breath: Float, sway: Float) {
    drawCover(art.closed, topLeft, dst, alpha, dx = sway, dy = sway * 0.5f)
    if (alpha <= 0.01f) return
    val s = sunOnScreen(art.closed, topLeft, dst)
    val r = dst.width * 0.16f * (0.9f + 0.2f * breath)
    drawCircle(
        Brush.radialGradient(listOf(Color(0xFFFFE2AA).copy(alpha = 0.75f * breath * alpha), Color(0xFFFFAA5A).copy(alpha = 0.22f * breath * alpha), Color.Transparent), s, r),
        r, s, blendMode = BlendMode.Screen,
    )
}

/**
 * O fundo do Firewall (2.3.0). [k] = quanto do Firewall está na tela; [wide] = Fold aberto; [unfoldP] = andamento da
 * abertura do Fold (1 = já aberto); [breathT] = tempo do brilho do sol (0..1); [driftT] = vai e vem lento da imagem (0..1).
 */
internal fun DrawScope.drawSpaceFirewall(art: SpaceFwArt, k: Float, wide: Boolean, unfoldP: Float, breathT: Float, driftT: Float, nowMs: Long) {
    if (k <= 0.01f) return
    val breath = SpaceFwLogic.sunBreath(breathT)
    val sway = sin(2f * PI.toFloat() * driftT) * size.width * 0.006f
    val globe = art.globe
    val sky = art.sky
    if (!wide || globe == null || sky == null) {
        drawClosed(art, Offset.Zero, size, k, breath, sway)
        return
    }
    val u = SpaceFwLogic.unfold(unfoldP)
    drawCover(sky, Offset.Zero, size, k, dx = sway, dy = sway * 0.5f)
    val c = Offset(size.width * SpaceFwLogic.GLOBE_X, size.height * SpaceFwLogic.GLOBE_Y)
    val r = size.height * SpaceFwLogic.GLOBE_R
    // ao abrir, a câmera começa perto da borda de cima da Terra (onde estava a tela fechada) e se afasta
    val pivot = Offset(c.x, c.y - r)
    if (u.globeScale > 1.001f) {
        withTransform({ scale(u.globeScale, u.globeScale, pivot) }) { globe.draw(this, c, r, nowMs, k * u.globeAlpha) }
    } else globe.draw(this, c, r, nowMs, k * u.globeAlpha)
    // a tela fechada, na metade da direita (onde ela fica no aparelho), cresce e some
    if (u.closedAlpha > 0.01f) {
        val half = Size(size.width * 0.5f, size.height)
        val left = Offset(size.width * 0.5f, 0f)
        withTransform({
            translate(size.width * u.closedDx, size.height * u.closedDy)
            scale(u.closedScale, u.closedScale, Offset(left.x + half.width / 2f, half.height * 0.66f))
        }) {
            drawRect(Color.Black, left, half, alpha = k * u.closedAlpha)
            drawClosed(art, left, half, k * u.closedAlpha, breath, 0f)
        }
    }
}
