package com.coffeelabs.monitor.ui.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.helioTopInset
import com.coffeelabs.monitor.ui.theme.LocalPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** A cena pequena de cada painel (2.0.0): o desenho e a cor dele. */
internal enum class Hero(val color: Color) {
    BARS(Color(0xFFA29BE0)), WAVES(Color(0xFFD0629E)), VAULT(Color(0xFFE0B45C)), NET(Color(0xFF3FB0C0)), LINE(Color(0xFF43C98A)),
    ATOMS(Color(0xFFD99A3C)), GLOBE(Color(0xFF4C9BD6)), CABLE(Color(0xFF9C88F0)), LOOKS(Color(0xFFE0903A)), RADAR(Color(0xFFFF6B5E)), BOARD(Color(0xFF3FD0E0)),
    /** 2.1.0: os chats que ainda abriam no palco antigo. */
    FIRE(Color(0xFFF2704F)), BOLT(Color(0xFF8FA6F5)), LAYERS(Color(0xFF7FA0E8)), FIELD(Color(0xFF6CC47E)), PAGES(Color(0xFFA897E8));

    companion object {
        /** [id] = o chat aberto, ou o nome da aba. */
        fun of(id: String): Pair<Hero, Color> = when (id) {
            "bg" -> BARS to BARS.color
            "notifs" -> WAVES to WAVES.color
            "vault" -> VAULT to VAULT.color
            "apis" -> NET to NET.color
            "wallet" -> LINE to LINE.color
            "usbc" -> CABLE to CABLE.color
            "fundos" -> LOOKS to LOOKS.color
            "alertas" -> RADAR to RADAR.color
            "firewall" -> FIRE to FIRE.color
            "storm" -> BOLT to BOLT.color
            "storage" -> LAYERS to LAYERS.color
            "campo" -> FIELD to FIELD.color
            "manual" -> PAGES to PAGES.color
            "casa" -> WAVES to Color(0xFF4F9DFF)
            "seguranca" -> RADAR to Color(0xFF3DDC97)
            "pesquisas" -> GLOBE to Color(0xFF62A6E0)
            else -> NET to Color(0xFF4F9DFF)
        }
    }
}

/**
 * O fundo de um painel no visual 2.0: uma folha sólida (o céu fica na casa do Hélio, o chat inicial) com a cena do chat
 * no alto, à direita, atrás do título. Os textos e cartões do painel ficam por cima, como sempre.
 */
@Composable
internal fun PanelBackdrop(id: String) {
    val p = LocalPalette.current
    val sheet = lerp(lerp(Color(0xFFF3F6FA), Color(0xFF0C0F16), p.darkness), Color(0xFF160E15), p.dusk)
    val clock = rememberHelioClock(true)
    val top = helioTopInset()
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to sheet, 0.7f to sheet, 1f to lerp(sheet, Depth.panel, 0.9f)))) {
        Canvas(
            Modifier.fillMaxWidth().height(top + if (id == "campo") 340.dp else 190.dp)
                // 2.1.0: a cena acompanha o cabeçalho: sobe e some quando a lista empurra
                .graphicsLayer { translationY = -PanelLook.px * 0.7f; alpha = 1f - 0.75f * PanelLook.part },
        ) {
            val (hero, color) = Hero.of(id)
            val c = if (p.darkness < 0.5f) lerp(color, Color(0xFF10151C), 0.25f) else color
            drawHero(hero, if (hero == Hero.FIELD) c.copy(alpha = 0.5f) else c, clock.floatValue, Size(size.width, 190.dp.toPx()), top.toPx())
            if (hero == Hero.FIELD) return@Canvas
            drawRect(Brush.verticalGradient(0.55f to Color.Transparent, 1f to sheet))
            // o lado do título fica limpo: a cena some antes de encostar nas letras
            drawRect(Brush.horizontalGradient(0.46f to sheet.copy(alpha = 0.96f), 0.70f to sheet.copy(alpha = 0f)))
        }
    }
}

private const val TAU = 2f * PI.toFloat()

/** Um número fixo e "sorteado" para cada peça (0..1): a cena é sempre a mesma, sem guardar nada. */
private fun rnd(i: Float): Float { val x = sin(i * 127.1f + 11.7f) * 43758.547f; return x - kotlin.math.floor(x) }

private fun DrawScope.glowDot(c: Offset, r: Float, color: Color) {
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.45f), Color.Transparent), center = c, radius = r * 5f), radius = r * 5f, center = c)
    drawCircle(color, radius = r, center = c)
}

/** [t] em segundos; [area] = o tamanho útil, [oy] = onde ela começa. A cena mora na metade direita, longe do título. */
private fun DrawScope.drawHero(hero: Hero, a: Color, t: Float, area: Size, oy: Float) {
    val u = 1.dp.toPx()
    val w = area.width
    val h = area.height
    // 2.1.0: no Campo as linhas do ímã ficam no meio da tela, atrás do número; nos outros, à direita, longe do nome
    val mid = hero == Hero.FIELD
    val cx = if (mid) w * 0.5f else if (hero == Hero.VAULT) w * 0.70f else w * 0.79f
    val cy = if (mid) oy + 196.dp.toPx() else oy + h * 0.44f
    val white = Color(0xFFEAF2FF)
    when (hero) {
        Hero.WAVES -> {
            for (i in 0 until 5) {
                val p = (t * 0.16f + i / 5f) % 1f
                val rx = (14f + p * 150f) * u
                drawOval(a.copy(alpha = (1f - p) * 0.55f), Offset(cx - rx, cy - rx * 0.55f), Size(rx * 2f, rx * 1.1f), style = Stroke(1.5f * u))
            }
            for (i in 0 until 6) { val k = i / 6f * TAU + t * 0.06f * (if (i % 2 == 0) 1 else -1); val r = (40f + (i % 3) * 26f) * u; glowDot(Offset(cx + cos(k) * r * 1.2f, cy + sin(k) * r * 0.6f), 2.8f * u, white) }
            glowDot(Offset(cx, cy), 5f * u, a)
        }
        Hero.RADAR -> {
            val r = 66f * u
            for (i in 1..3) drawCircle(a.copy(alpha = 0.24f), radius = r * i / 3f, center = Offset(cx, cy), style = Stroke(u))
            val an = t * 0.9f
            for (i in 0 until 30) { val k = an - i * 0.028f; val f = 1f - i / 30f; drawLine(a.copy(alpha = 0.30f * f * f), Offset(cx, cy), Offset(cx + cos(k) * r, cy + sin(k) * r), 2.4f * u) }
            val spots = floatArrayOf(0.7f, 0.5f, 2.1f, 0.8f, 3.6f, 0.6f, 5.2f, 0.86f)
            for (i in 0 until 4) { val k = spots[i * 2]; val d = ((an - k) % TAU + TAU) % TAU; glowDot(Offset(cx + cos(k) * r * spots[i * 2 + 1], cy + sin(k) * r * spots[i * 2 + 1]), 2.8f * u, (if (i == 0) a else white).copy(alpha = 0.25f + 0.75f * exp(-d * 0.7f))) }
        }
        Hero.LINE -> {
            fun y(x: Float) = oy + h * 0.42f + (sin(x * 5.2f + t * 0.55f) * 14f + sin(x * 11.7f - t * 0.8f) * 7f + sin(x * 23f + t * 1.1f) * 2.5f - x * 26f) * u
            val line = Path()
            for (i in 0..80) { val x = i / 80f; if (i == 0) line.moveTo(0f, y(x)) else line.lineTo(x * w, y(x)) }
            val fill = Path().apply { addPath(line); lineTo(w, oy + h); lineTo(0f, oy + h); close() }
            drawPath(fill, Brush.verticalGradient(listOf(a.copy(alpha = 0.32f), Color.Transparent), startY = oy + h * 0.1f, endY = oy + h))
            drawPath(line, a, style = Stroke(2.2f * u, cap = StrokeCap.Round))
            glowDot(Offset(w * 0.93f, y(0.93f)), 3f * u, a)
        }
        Hero.ATOMS -> {
            val cores = longArrayOf(0xFF5A6270, 0xFF6FE3F2, 0xFFFFD27A, 0xFFB9724A, 0xFF9B6CF0, 0xFFE8EDF5, 0xFF4F9DFF)
            cores.forEachIndexed { i, v ->
                val c = Color(v)
                val o = Offset(w * (0.64f + 0.31f * i / 6f), oy + h * (0.24f + (i % 2) * 0.20f) + sin(t * 0.8f + i) * 4f * u)
                val r = 8.5f * u
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.30f), Color.Transparent), center = o, radius = r * 2.4f), radius = r * 2.4f, center = o)
                drawCircle(Brush.radialGradient(listOf(Color.White, c, Color(0xFF05070D)), center = Offset(o.x - r * 0.35f, o.y - r * 0.4f), radius = r * 1.5f), radius = r, center = o)
                for (e in 0 until 2 + i % 3) { val k = t * (1.3f + e * 0.23f) + i + e * TAU / (2 + i % 3); val tl = e * 1.05f; val ex = cos(k) * r * 1.7f; val ey = sin(k) * r * 0.5f; drawCircle(white, radius = 1.6f * u, center = Offset(o.x + ex * cos(tl) - ey * sin(tl), o.y + ex * sin(tl) + ey * cos(tl))) }
            }
        }
        Hero.GLOBE -> {
            val r = 60f * u
            for (i in 0 until 6) { val k = kotlin.math.abs(cos(i / 6f * PI.toFloat() + t * 0.25f)) * r; drawOval(a.copy(alpha = 0.36f), Offset(cx - k, cy - r), Size(k * 2f, r * 2f), style = Stroke(u)) }
            for (i in -2..2) { val yy = i * r / 3f; val k = kotlin.math.sqrt(r * r - yy * yy); drawOval(a.copy(alpha = 0.36f), Offset(cx - k, cy + yy - 6f * u), Size(k * 2f, 12f * u), style = Stroke(u)) }
            val s = sin(t * 0.8f) * r
            val hw = kotlin.math.sqrt((r * r - s * s).coerceAtLeast(0f))
            drawLine(white, Offset(cx - hw, cy + s), Offset(cx + hw, cy + s), 1.8f * u, StrokeCap.Round)
        }
        Hero.NET -> {
            val n = floatArrayOf(0.66f, 0.27f, 0.69f, 0.63f, 0.72f, 0.18f, 0.76f, 0.50f, 0.90f, 0.30f, 0.92f, 0.64f)
            val pts = List(6) { i -> Offset(w * n[i * 2] + sin(t * 0.6f + i) * 4f * u, oy + h * n[i * 2 + 1] + cos(t * 0.5f + i * 2) * 4f * u) }
            val links = intArrayOf(0, 1, 0, 2, 2, 4, 1, 3, 3, 4, 3, 5, 2, 3)
            for (i in 0 until links.size / 2) { val p = pts[links[i * 2]]; val q = pts[links[i * 2 + 1]]; drawLine(a.copy(alpha = 0.32f), p, q, 1.2f * u); val k = (t * 0.32f + i * 0.23f) % 1f; glowDot(p + (q - p) * k, 1.7f * u, white) }
            pts.forEachIndexed { i, p -> glowDot(p, (if (i % 3 == 0) 5.5f else 3.8f) * u, a) }
        }
        Hero.CABLE -> {
            fun f(q: Float) = Offset(w * (0.54f + q * 0.38f), cy + sin(q * 6f + t * 0.6f) * 13f * u)
            val path = Path(); for (i in 0..50) { val q = f(i / 50f); if (i == 0) path.moveTo(q.x, q.y) else path.lineTo(q.x, q.y) }
            drawPath(path, Color(0xFF1B2030), style = Stroke(13f * u, cap = StrokeCap.Round))
            drawPath(path, a.copy(alpha = 0.28f), style = Stroke(9f * u, cap = StrokeCap.Round))
            for (i in 0 until 8) glowDot(f((t * 0.28f + i / 8f) % 1f), 2.3f * u, if (i % 3 == 0) white else a)
            val e = f(1f)
            drawRoundRect(Color(0xFF39415A), Offset(e.x - 5f * u, e.y - 11f * u), Size(28f * u, 22f * u), CornerRadius(7f * u))
        }
        Hero.BARS -> {
            val x0 = w * 0.60f
            val bw = (w * 0.95f - x0) / 15f
            val base = oy + h * 0.82f
            for (i in 0 until 15) {
                val v = 0.18f + 0.72f * kotlin.math.abs(sin(i * 0.9f + 0.5f) * cos(i * 0.37f)) * (0.86f + 0.14f * sin(t * 1.8f + i * 0.8f))
                val bh = v * h * 0.68f
                drawRoundRect(Brush.verticalGradient(listOf(a.copy(alpha = 0.85f), a.copy(alpha = 0.04f)), startY = base - bh, endY = base), Offset(x0 + i * bw + 1.5f * u, base - bh), Size(bw - 3f * u, bh), CornerRadius(3f * u))
            }
        }
        Hero.VAULT -> {
            floatArrayOf(58f, 43f, 28f).forEachIndexed { i, rr ->
                val r = rr * u
                val k = Math.toDegrees((t * (if (i % 2 == 0) 0.16f else -0.22f) + i).toDouble()).toFloat()
                drawCircle(a.copy(alpha = 0.16f), radius = r, center = Offset(cx, cy), style = Stroke(7f * u))
                for (s in 0 until 3) drawArc(a.copy(alpha = 0.75f - i * 0.12f), k + s * 120f, 46f + 11f * sin(t + i), false, Offset(cx - r, cy - r), Size(r * 2f, r * 2f), style = Stroke(7f * u, cap = StrokeCap.Round))
            }
            glowDot(Offset(cx, cy), 6f * u, Color(0xFFFFF1D6))
        }
        Hero.LOOKS -> {
            val tops = longArrayOf(0xFF2465C4, 0xFF5B1E3A, 0xFF050912, 0xFF0A0A22, 0xFF141C30, 0xFF050305)
            val lows = longArrayOf(0xFFBFE0FF, 0xFFF58A44, 0xFF1A3A86, 0xFF5A3BA8, 0xFF5E7299, 0xFFFF8A34)
            (0 until 6).sortedBy { sin(it / 6f * TAU + t * 0.22f) }.forEach { i ->
                val p = i / 6f * TAU + t * 0.22f
                val z = sin(p)
                val o = Offset(cx + cos(p) * w * 0.145f, cy + z * 28f * u)
                val r = (16f + z * 6f) * u
                drawCircle(Brush.verticalGradient(listOf(Color(tops[i]), Color(lows[i])), startY = o.y - r, endY = o.y + r), radius = r, center = o, alpha = 0.7f + 0.3f * z)
                drawCircle(Color.White.copy(alpha = 0.30f), radius = r, center = o, style = Stroke(u))
            }
        }
        Hero.BOARD -> {
            val s = 22f * u
            val x0 = w * 0.61f
            for (r in 0 until 5) for (k in 0 until 7) {
                val o = Offset(x0 + k * s, oy + h * 0.08f + r * s)
                drawRoundRect(a.copy(alpha = 0.16f), Offset(o.x + 1.2f * u, o.y + 1.2f * u), Size(s - 2.4f * u, s - 2.4f * u), CornerRadius(5f * u), style = Stroke(u))
                val n = ((r * 7 + k) * 37 % 11) - 7
                for (e in 0 until n.coerceAtLeast(0)) { val q = t * 1.1f * n + e * TAU / n + r; val d = if (n > 1) 5f * u else 0f; drawCircle(if ((r + k) % 2 == 0) a else Color(0xFF4C8CFF), radius = 2.7f * u, center = Offset(o.x + s / 2f + cos(q) * d, o.y + s / 2f + sin(q) * d)) }
            }
        }
        Hero.FIRE -> {
            val y0 = oy + h * 0.66f
            for (i in 0 until 54) {
                val k = rnd(i.toFloat())
                val p = (t * (0.30f + k * 0.35f) + rnd(i + 40f)) % 1f
                val r = ((1f - p) * (22f + k * 22f) * u).coerceAtLeast(1f)
                val o = Offset(cx + (rnd(i + 7f) - 0.5f) * 108f * u * (1f - p * 0.72f) + sin(t * 1.7f + i + p * 5f) * 13f * u * p, y0 + 26f * u - p * (100f + k * 34f) * u)
                val hot = 1f - p
                val c = Color(1f, (70f + 150f * hot) / 255f, (20f + 80f * hot * hot) / 255f, 0.26f * sin(PI.toFloat() * minOf(1f, p * 1.15f + 0.06f)).coerceAtLeast(0f))
                drawCircle(Brush.radialGradient(listOf(c, c.copy(alpha = 0f)), center = o, radius = r), radius = r, center = o)
            }
            for (i in 0 until 20) { val p = (t * (0.18f + rnd(i.toFloat()) * 0.22f) + rnd(i + 3f)) % 1f; drawCircle(Color(0xFFFFB060).copy(alpha = (1f - p) * 0.8f), radius = 1.3f * u, center = Offset(cx + (rnd(i + 9f) - 0.5f) * 150f * u + sin(t + i) * 8f * u, y0 + 20f * u - p * 130f * u)) }
        }
        Hero.BOLT -> {
            for (j in 0 until 3) {
                val per = 3.6f + j * 1.3f
                val q = t / per + j * 0.37f
                val k = kotlin.math.floor(q)
                val p = q - k
                val al = exp(-p * 7f) * (if (p < 0.02f) p / 0.02f else 1f)
                if (al < 0.02f) continue
                var x = w * (0.50f + 0.42f * rnd(k * 3f + j))
                var y = oy - 4f * u
                val path = Path().apply { moveTo(x, y) }
                var n = 0
                while (y < oy + h * 0.9f && n < 24) { y += (11f + rnd(k + n) * 9f) * u; x += (rnd(k * 7f + n) - 0.5f) * 30f * u; path.lineTo(x, y); n++ }
                drawPath(path, a.copy(alpha = al * 0.22f), style = Stroke(13f * u, cap = StrokeCap.Round))
                drawPath(path, a.copy(alpha = al * 0.55f), style = Stroke(5f * u, cap = StrokeCap.Round))
                drawPath(path, Color(0xFFF0F6FF).copy(alpha = al), style = Stroke(1.7f * u, cap = StrokeCap.Round))
            }
            for (i in 0 until 30) { val y = oy + (rnd(i.toFloat()) * h + t * 190f * u * (0.6f + rnd(i + 4f) * 0.5f)) % h; val x = w * (0.35f + 0.65f * rnd(i + 8f)); drawLine(Color(0xFF96AFE6).copy(alpha = 0.22f), Offset(x, y), Offset(x - 2.4f * u, y + 13f * u), u) }
        }
        Hero.LAYERS -> {
            for (i in 5 downTo 0) {
                val y = oy + h * 0.24f + i * 15f * u + sin(t * 0.9f - i * 0.55f) * 4f * u
                val ww = 70f * u
                val d = Path().apply { moveTo(cx, y - 22f * u); lineTo(cx + ww, y); lineTo(cx, y + 22f * u); lineTo(cx - ww, y); close() }
                drawPath(d, a.copy(alpha = 0.13f + 0.05f * (5 - i)))
                drawPath(d, Color(0xFFCFE0FF).copy(alpha = 0.18f + 0.08f * (5 - i)), style = Stroke(u))
            }
            glowDot(Offset(cx, oy + h * 0.05f + ((t * 0.35f) % 1f) * h * 0.7f), 2.6f * u, white)
        }
        Hero.FIELD -> {
            // as linhas do ímã abrem com o que o sensor está sentindo agora
            val force = 1f + 0.55f * FieldLive.intensity.coerceIn(0f, 1f)
            val d = 22f * u
            for (s in intArrayOf(-1, 1)) for (i in 1..6) {
                val rr = (i * (if (mid) 19f else 13f) + 3f * sin(t * 1.1f + i * 0.6f)) * u * force
                val path = Path()
                for (n in 0..32) { val k = n / 32f * PI.toFloat(); val x = cx - cos(k) * (d + rr * 0.72f); val y = cy + s * sin(k) * rr; if (n == 0) path.moveTo(x, y) else path.lineTo(x, y) }
                drawPath(path, a.copy(alpha = (0.62f - i * 0.075f).coerceAtLeast(0.08f)), style = Stroke(1.4f * u))
                val q = ((t * 0.22f * force + i * 0.17f) % 1f) * PI.toFloat()
                drawCircle(white, radius = 1.7f * u, center = Offset(cx - cos(q) * (d + rr * 0.72f), cy + s * sin(q) * rr))
            }
            if (!mid) drawRoundRect(Color(0xFFE4574D), Offset(cx - d, cy - 9f * u), Size(d, 18f * u), CornerRadius(4f * u))
            if (!mid) drawRoundRect(Color(0xFF4C8CFF), Offset(cx, cy - 9f * u), Size(d, 18f * u), CornerRadius(4f * u))
        }
        Hero.PAGES -> {
            for (i in 4 downTo 0) {
                val k = Math.toDegrees((-0.20f + i * 0.085f + sin(t * 0.7f + i * 0.5f) * 0.02f).toDouble()).toFloat()
                val o = Offset(cx + i * 8f * u, cy + 6f * u - i * 5f * u)
                rotate(k, o) {
                    val tl = Offset(o.x - 38f * u, o.y - 50f * u)
                    drawRoundRect(if (i > 0) a.copy(alpha = 0.12f + 0.04f * (4 - i)) else Color(0xFF1D2233), tl, Size(76f * u, 100f * u), CornerRadius(9f * u))
                    drawRoundRect(Color(0xFFD9D2F5).copy(alpha = 0.28f), tl, Size(76f * u, 100f * u), CornerRadius(9f * u), style = Stroke(u))
                    if (i == 0) for (n in 0 until 6) drawRoundRect(Color(0xFFD9D2F5).copy(alpha = 0.25f + 0.4f * maxOf(0f, sin(t * 1.4f - n * 0.6f))), Offset(o.x - 27f * u, o.y - 34f * u + n * 12f * u), Size((if (n % 3 == 2) 32f else 54f) * u, 4f * u), CornerRadius(2f * u))
                }
            }
        }
    }
}
