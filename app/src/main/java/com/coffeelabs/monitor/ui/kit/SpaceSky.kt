package com.coffeelabs.monitor.ui.kit

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Fundo "Espaço" do Hélio, refeito na 1.41.0 para parecer fotografia e dar sensação de tamanho: céu preto, a faixa
 * da galáxia com suas faixas de poeira, estrelas pequenas (muitas fracas, poucas fortes, sem raios), uma lua em
 * fase fina e, embaixo, a borda de um planeta gigante com o sol nascendo atrás dele.
 *
 * A imagem é calculada ponto por ponto em [SpaceRender], UMA vez por tamanho de tela, fora da linha que desenha
 * (não trava a tela), e fica guardada. Depois as camadas só deslizam de lado, cada uma mais que a de trás
 * (paralaxe): galáxia e estrelas quase paradas, a lua um pouco, o planeta mais. Nenhuma foto ou arquivo de fora.
 */
internal class SpaceSky {

    /** Desenha o espaço. [k] = quanto dele aparece; [sway] = balanço da câmera (-1..1); [t] = tempo em laço (0..1), para o sol respirar. */
    fun DrawScope.drawSpace(k: Float, sway: Float, t: Float) {
        drawRect(SkyBase.copy(alpha = k))
        val margin = MARGIN.dp.toPx()
        val lw = (size.width + 2f * margin).roundToInt()
        val lh = size.height.roundToInt()
        if (lw <= 0 || lh <= 0) return
        val art = Art.of(lw, lh, density) ?: return
        val show = k * art.fade()
        // a imagem guardada pode ser de outro tamanho (teclado abrindo, por exemplo): estica enquanto a nova não fica pronta
        scale(lw / art.w.toFloat(), lh / art.h.toFloat(), pivot = Offset.Zero) {
            val w = art.w
            val h = art.h
            val full = IntSize(w, h)
            fun left(layer: Parallax25.Layer) = -margin + Parallax25.shift(layer, sway).dp.toPx()
            // 1. bem longe: a galáxia e as estrelas
            translate(left = left(Parallax25.Layer.STARS)) {
                drawImage(art.sky, dstSize = full, alpha = show, filterQuality = FilterQuality.Low)
                for (b in art.stars) {
                    drawPoints(b.points, PointMode.Points, b.color.copy(alpha = b.alpha * show), strokeWidth = b.radius.dp.toPx() * 2f, cap = StrokeCap.Round)
                }
                val hr = 6.dp.toPx()
                for (s in art.halos) {
                    drawCircle(Brush.radialGradient(listOf(s.color.copy(alpha = 0.24f * show), Color.Transparent), center = s.at, radius = hr), radius = hr, center = s.at)
                }
            }
            // 2. a lua
            translate(left = left(Parallax25.Layer.HAZE)) {
                val d = (SpaceRender.MOON_R_DP * 2f).dp.toPx() * art.moon.width / (art.moon.width - 3f)
                drawImage(
                    art.moon,
                    dstOffset = IntOffset((w / 2f + SpaceRender.MOON_X * h - d / 2f).roundToInt(), (SpaceRender.MOON_Y * h - d / 2f).roundToInt()),
                    dstSize = IntSize(d.roundToInt(), d.roundToInt()), alpha = show, filterQuality = FilterQuality.Low,
                )
            }
            // 3. perto: o sol nascendo e o planeta na frente dele
            translate(left = left(Parallax25.Layer.FLOOR)) {
                val sun = Offset(w / 2f + SpaceRender.SUN_X * h, SpaceRender.sunY * h)
                val glow = show * (0.95f + 0.05f * sin(2f * PI.toFloat() * t))
                val far = 190.dp.toPx()
                drawCircle(
                    Brush.radialGradient(
                        0f to Color.White.copy(alpha = glow), 0.035f to SunCore.copy(alpha = 0.92f * glow), 0.10f to SunWarm.copy(alpha = 0.47f * glow),
                        0.26f to SunHaze.copy(alpha = 0.17f * glow), 0.55f to SunBlue.copy(alpha = 0.055f * glow), 1f to Color.Transparent,
                        center = sun, radius = far,
                    ),
                    radius = far, center = sun,
                )
                val top = (SpaceRender.PLANET_TOP * h).roundToInt()
                drawImage(art.planet, dstOffset = IntOffset(0, top), dstSize = IntSize(w, h - top), alpha = show, filterQuality = FilterQuality.Low)
                // o clarão do sol vaza por cima da borda, como numa câmera
                val near = 46.dp.toPx()
                drawCircle(
                    Brush.radialGradient(
                        0f to Color.White.copy(alpha = 0.98f * glow), 0.12f to SunCore.copy(alpha = 0.78f * glow), 0.45f to SunWarm.copy(alpha = 0.16f * glow), 1f to Color.Transparent,
                        center = sun, radius = near,
                    ),
                    radius = near, center = sun,
                )
            }
        }
        // embaixo escurece um pouco, para o campo de escrever e os textos pequenos lerem bem
        val fade = size.height * 0.17f
        drawRect(
            Brush.verticalGradient(listOf(Color.Transparent, SkyBase.copy(alpha = 0.60f * k)), startY = size.height - fade, endY = size.height),
            topLeft = Offset(0f, size.height - fade), size = Size(size.width, fade),
        )
    }

    /** Estrelas de mesmo brilho e cor, desenhadas de uma vez só. */
    private class StarBucket(val color: Color, val alpha: Float, val radius: Float, val points: List<Offset>)

    /** Brilho macio em volta das poucas estrelas mais fortes. */
    private class Halo(val at: Offset, val color: Color)

    /** O fundo pronto para um tamanho de tela ([w] x [h] pontos, já com a sobra dos lados). */
    private class Art(
        val w: Int, val h: Int, val sky: ImageBitmap, val planet: ImageBitmap, val moon: ImageBitmap,
        val stars: List<StarBucket>, val halos: List<Halo>, instant: Boolean,
    ) {
        private val born = if (instant) 0L else System.nanoTime()

        /** Na primeira vez o fundo aparece aos poucos (0..1), em vez de estalar na tela. */
        fun fade(): Float = if (born == 0L) 1f else ((System.nanoTime() - born) / 700_000_000f).coerceIn(0f, 1f)

        companion object {
            // Guardado para o app inteiro: trocar de chat ou de aba não refaz a conta. Só a linha que desenha mexe aqui.
            private val ready = ArrayList<Art>(KEEP)
            private val done = ConcurrentLinkedQueue<Art>()
            private var making = 0L

            /** O fundo desse tamanho. Se ainda não existe, começa a fazer (em outra linha) e devolve o mais recente, ou nada. */
            fun of(w: Int, h: Int, density: Float): Art? {
                while (true) {
                    val fresh = done.poll() ?: break
                    ready.removeAll { it.w == fresh.w && it.h == fresh.h }
                    if (ready.size >= KEEP) ready.removeAt(0)
                    ready += fresh
                    if (making == key(fresh.w, fresh.h)) making = 0L
                }
                ready.firstOrNull { it.w == w && it.h == h }?.let { return it }
                if (making != key(w, h)) {
                    making = key(w, h)
                    val instant = ready.isNotEmpty()
                    thread(name = "helio-espaco", isDaemon = true, priority = Thread.MIN_PRIORITY) {
                        // sem memória para a imagem (ou outro tropeço), fica só o céu preto: o Hélio não cai por causa do fundo
                        runCatching { build(w, h, density, instant) }.onSuccess { done.add(it) }
                    }
                }
                return ready.lastOrNull()
            }

            private fun key(w: Int, h: Int): Long = (w.toLong() shl 32) or h.toLong()

            private fun build(w: Int, h: Int, density: Float, instant: Boolean): Art {
                // a galáxia é macia: um quarto do tamanho basta. O planeta tem a borda fina: metade.
                val sw = (w / 4).coerceAtLeast(1)
                val sh = (h / 4).coerceAtLeast(1)
                val sky = image(SpaceRender.sky(sw, sh), sw, sh)
                val pw = (w / 2).coerceAtLeast(1)
                val ph = (h * (1f - SpaceRender.PLANET_TOP) / 2f).toInt().coerceAtLeast(1)
                val planet = image(SpaceRender.planet(pw, ph), pw, ph)
                val ms = (SpaceRender.MOON_R_DP * 2f * density * 0.75f).toInt().coerceAtLeast(8) + 4
                val moon = image(SpaceRender.moon(ms), ms, ms)
                val all = SpaceRender.stars(w.toFloat() / h)
                val stars = all.groupBy { it.level * 16 + it.tint }.map { (key, list) ->
                    StarBucket(Color(SpaceRender.starTints[key % 16]), SpaceRender.starAlpha(key / 16), SpaceRender.starRadius(key / 16), list.map { Offset(it.fx * w, it.fy * h) })
                }
                val halos = all.filter { it.level == SpaceRender.LEVELS - 1 }.map { Halo(Offset(it.fx * w, it.fy * h), Color(SpaceRender.starTints[it.tint])) }
                return Art(w, h, sky, planet, moon, stars, halos, instant)
            }

            private fun image(px: IntArray, w: Int, h: Int): ImageBitmap = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }

    private companion object {
        /** Sobra de cada lado, em dp, para o deslize nunca mostrar a borda da imagem. */
        const val MARGIN = 40f
        /** Quantos tamanhos de tela ficam guardados (o normal e o com teclado, por exemplo). */
        const val KEEP = 2

        val SkyBase = Color(0xFF020308)
        val SunCore = Color(0xFFFFFAF0)
        val SunWarm = Color(0xFFFFE8C4)
        val SunHaze = Color(0xFFD6C4DC)
        val SunBlue = Color(0xFF5A82E6)
    }
}
