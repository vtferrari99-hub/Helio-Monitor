package com.coffeelabs.monitor.ui.kit

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.ByteBuffer

/** O índice de um arquivo de blocos ("ZTER"): onde começa e quanto mede cada bloco. Sem Android, para dar para testar. */
class EarthIndex private constructor(private val at: Map<Int, LongArray>) {
    val size: Int get() = at.size
    fun find(x: Int, y: Int): LongArray? = at[y * 4096 + x]

    companion object {
        const val HEAD = 12
        const val ROW = 12

        /** Quantos bytes o cabeçalho ocupa (a partir dos 12 primeiros). */
        fun length(head: ByteArray): Int = HEAD + ROW * DataInputStream(ByteArrayInputStream(head)).run {
            require(readInt() == 0x5A544552) { "não é um arquivo de blocos" }
            require(readInt() == 1) { "versão desconhecida" }
            readInt().also { require(it in 1..65536) { "índice estranho" } }
        }

        fun read(bytes: ByteArray): EarthIndex {
            val n = (length(bytes) - HEAD) / ROW
            val d = DataInputStream(ByteArrayInputStream(bytes, HEAD, n * ROW))
            val m = HashMap<Int, LongArray>(n * 2)
            repeat(n) {
                val x = d.readUnsignedShort()
                val y = d.readUnsignedShort()
                m[y * 4096 + x] = longArrayOf(d.readInt().toLong(), d.readInt().toLong())
            }
            return EarthIndex(m)
        }
    }
}

/** Os blocos do mapa (dia "d" e noite "n", níveis 5 a 7), lidos direto do APK pela posição. */
class EarthTiles(ctx: Context) : AutoCloseable {
    private class Pack(val fd: AssetFileDescriptor, val index: EarthIndex) {
        val channel = fd.createInputStream().channel
    }

    private val packs = HashMap<String, Pack>()

    init {
        for (k in listOf("d", "n")) for (z in EarthLogic.MIN_LEVEL..EarthLogic.MAX_LEVEL) {
            val fd = ctx.assets.openFd("earth/$k$z.bin")
            fd.createInputStream().use { s ->
                val head = ByteArray(EarthIndex.HEAD).also { DataInputStream(s).readFully(it) }
                val rest = ByteArray(EarthIndex.length(head) - EarthIndex.HEAD).also { DataInputStream(s).readFully(it) }
                packs["$k$z"] = Pack(ctx.assets.openFd("earth/$k$z.bin"), EarthIndex.read(head + rest))
            }
            fd.close()
        }
    }

    /** Um bloco e o pedaço dele que interessa: onde o mapa é liso (mar aberto) só existe a versão de um nível antes. */
    class Piece(val bitmap: Bitmap, val src: Rect)

    fun load(kind: String, z: Int, x: Int, y: Int): Piece? {
        var l = z
        var bx = x
        var by = y
        var left = 0f
        var top = 0f
        var side = 1f
        while (true) {
            val p = packs["$kind$l"] ?: return null
            val at = p.index.find(bx, by)
            if (at != null) {
                val buf = ByteBuffer.allocate(at[1].toInt())
                var pos = p.fd.startOffset + at[0]
                while (buf.hasRemaining()) { val n = p.channel.read(buf, pos); if (n <= 0) return null; pos += n }
                val b = BitmapFactory.decodeByteArray(buf.array(), 0, buf.position()) ?: return null
                val s = EarthLogic.BLOCK
                return Piece(b, Rect((left * s).toInt(), (top * s).toInt(), ((left + side) * s).toInt(), ((top + side) * s).toInt()))
            }
            if (l <= EarthLogic.MIN_LEVEL) return null
            left = (bx and 1) * 0.5f + left * 0.5f
            top = (by and 1) * 0.5f + top * 0.5f
            side *= 0.5f
            bx = bx shr 1
            by = by shr 1
            l--
        }
    }

    override fun close() { packs.values.forEach { runCatching { it.channel.close() }; runCatching { it.fd.close() } } }
}

/** O mosaico pronto: os blocos de [win] lado a lado, em cima o dia e embaixo a noite. */
class EarthMosaic(val win: EarthLogic.Win, val bitmap: Bitmap, internal val image: Image)

/**
 * Monta o mosaico na placa de vídeo, fora da tela: o que já estava no mosaico de antes é copiado dele, e só os blocos
 * novos são lidos do APK. Usar sempre na mesma linha de trabalho.
 */
@RequiresApi(33)
class EarthMosaicGpu(private val tiles: EarthTiles, private val cols: Int, private val rows: Int) : AutoCloseable {
    private val s = EarthLogic.BLOCK
    private val w = cols * s
    private val h = rows * s * 2
    private val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
    private val node = RenderNode("terra-mosaico").apply { setPosition(0, 0, w, h) }
    private val renderer = HardwareRenderer().apply { setSurface(reader.surface); setContentRoot(node); isOpaque = true }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.SRC }
    private val srgb = ColorSpace.get(ColorSpace.Named.SRGB)
    private var now: EarthMosaic? = null
    private var old: EarthMosaic? = null

    fun fits(win: EarthLogic.Win): Boolean = win.cols == cols && win.rows == rows

    /** O mosaico de antes já saiu da tela: devolve a imagem dele. Chamar um tempinho depois de trocar. */
    fun release() { old?.let { runCatching { it.image.close() } }; old = null }

    fun build(win: EarthLogic.Win): EarthMosaic? {
        release()
        val before = now?.takeIf { it.win.level == win.level }
        val fresh = ArrayList<EarthTiles.Piece>()
        val c = node.beginRecording()
        try {
            c.drawColor(android.graphics.Color.BLACK)
            for (j in 0 until rows) for (i in 0 until cols) {
                val x = win.x(i)
                val y = win.y0 + j
                val bi = before?.let { Math.floorMod(x - it.win.x0, it.win.world) } ?: -1
                val bj = before?.let { y - it.win.y0 } ?: -1
                for (k in 0..1) {
                    val dst = Rect(i * s, (j + k * rows) * s, (i + 1) * s, (j + 1 + k * rows) * s)
                    if (before != null && bi in 0 until cols && bj in 0 until rows) {
                        c.drawBitmap(before.bitmap, Rect(bi * s, (bj + k * rows) * s, (bi + 1) * s, (bj + 1 + k * rows) * s), dst, paint)
                    } else tiles.load(if (k == 0) "d" else "n", win.level, x, y)?.let { fresh += it; c.drawBitmap(it.bitmap, it.src, dst, paint) }
                }
            }
        } finally { node.endRecording() }
        renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
        fresh.forEach { it.bitmap.recycle() }
        val img = reader.acquireNextImage() ?: return null
        val hb = img.hardwareBuffer
        if (hb == null) { img.close(); return null }
        val bmp = Bitmap.wrapHardwareBuffer(hb, srgb)
        hb.close()
        if (bmp == null) { img.close(); return null }
        old = now
        return EarthMosaic(win, bmp, img).also { now = it }
    }

    override fun close() {
        runCatching { renderer.destroy() }
        release()
        now?.let { runCatching { it.image.close() } }
        now = null
        runCatching { reader.close() }
    }
}

/** A Terra na placa de vídeo: o mapa do globo inteiro e, de perto, o mosaico ([EarthShader]). */
@RequiresApi(33)
class EarthGpu(ctx: Context) {
    private val shader = RuntimeShader(EarthShader.SRC)
    private val brush = ShaderBrush(shader)
    private var set: EarthMosaic? = null

    init {
        fun image(name: String, size: Pair<String, String>, wrap: Boolean) {
            fun read(c: Bitmap.Config) = ctx.assets.open("earth/$name.webp").use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = c })
            }
            // direto na placa de vídeo (sem uma cópia a mais na memória); se o aparelho recusar, do jeito comum
            val b = runCatching { read(Bitmap.Config.HARDWARE) }.getOrNull() ?: read(Bitmap.Config.ARGB_8888) ?: error("sem a imagem $name")
            val x = if (wrap) Shader.TileMode.REPEAT else Shader.TileMode.CLAMP
            shader.setInputShader(size.first, BitmapShader(b, x, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
            shader.setFloatUniform(size.second, b.width.toFloat(), b.height.toFloat())
            if (name == "neb") shader.setInputShader("sMos", BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        }
        image("dia", "sDia" to "kDiaT", true)
        image("noite", "sNoi" to "kNoiT", true)
        image("nuvens", "sNuv" to "kNuvT", true)
        image("brilho", "sBri" to "kBriT", true)
        image("neb", "sNeb" to "kNebT", false)
    }

    /** [c] = centro e [r0] = raio com zoom 1 (px); [den] = px por dp. */
    fun draw(scope: DrawScope, m: EarthMotion, mosaic: EarthMosaic?, c: Offset, r0: Float, den: Float, nowMs: Long) {
        val cam = m.cam
        val r = r0 * cam.z.toFloat()
        val (lat, lon) = SpaceFwLogic.subsolar(nowMs)
        val sun = SpaceFwLogic.vec(lat, lon)
        val (f, g, u) = SpaceFwLogic.basis(cam.lon, cam.lat)
        shader.setFloatUniform("kFull", scope.size.width, scope.size.height)
        shader.setFloatUniform("kCen", c.x, c.y)
        shader.setFloatUniform("kPar", cam.lon.toFloat() * 1.2f, cam.lat.toFloat() * -1.2f)
        shader.setFloatUniform("kRai", r)
        shader.setFloatUniform("kDen", den)
        shader.setFloatUniform("kDri", SpaceFwLogic.cloudDrift(nowMs))
        shader.setFloatUniform("kReal", m.real)
        // as nuvens somem de perto, para o mapa nítido aparecer
        shader.setFloatUniform("kNub", m.clouds * ((5f - cam.z.toFloat()) / 2.4f).coerceIn(0f, 1f))
        shader.setFloatUniform("kZoo", cam.z.toFloat())
        shader.setFloatUniform("kFwd", f[0], f[1], f[2])
        shader.setFloatUniform("kRig", g[0], g[1], g[2])
        shader.setFloatUniform("kUpp", u[0], u[1], u[2])
        shader.setFloatUniform("kSol", sun[0], sun[1], sun[2])
        if (mosaic != null && mosaic !== set) {
            shader.setInputShader("sMos", BitmapShader(mosaic.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
            set = mosaic
        }
        val win = mosaic?.win
        shader.setFloatUniform("kWin", win?.x0?.toFloat() ?: 0f, win?.y0?.toFloat() ?: 0f, win?.world?.toFloat() ?: 1f, if (win != null) 1f else 0f)
        shader.setFloatUniform("kGra", win?.cols?.toFloat() ?: 1f, win?.rows?.toFloat() ?: 1f)
        shader.setFloatUniform("kMag", if (win != null) EarthLogic.magnify(r.toDouble(), cam.lat, win.level).toFloat() else 1f)
        scope.drawRect(brush)
    }
}
