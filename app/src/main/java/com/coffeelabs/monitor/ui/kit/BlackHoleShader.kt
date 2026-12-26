package com.coffeelabs.monitor.ui.kit

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import androidx.annotation.RequiresApi

/**
 * O buraco negro de verdade (1.87.0): um shader AGSL que roda na placa de vídeo. Cada ponto da tela lança um raio de
 * luz que a gravidade entorta, passo a passo (a conta de Schwarzschild); por isso o disco aparece por cima e por baixo
 * da sombra. O disco gira mais rápido perto do centro e brilha mais do lado que vem na sua direção.
 * O passo a passo do raio só guarda onde ele cruza o disco (até duas vezes); o desenho do disco vem depois, fora do
 * laço, para o programa caber no limite do Android ("program is too large" com o disco dentro do laço).
 *
 * O desenho é feito fora da tela, num tamanho que se ajusta ao celular ([BlackHoleLogic.adjust]: de 40% até a tela
 * cheia, a 60 quadros por segundo, ou 30 na economia de bateria ou quente), e a cena só estica a imagem pronta. Precisa do Android 13 (RuntimeShader); antes disso, ou se o shader não
 * compilar, a cena usa o desenho simples de [drawHoleFallback].
 */
internal object BlackHoleShader {
    const val SRC = """
uniform float2 uRes;
uniform float uTime;
uniform float uMode;
uniform float uAlert;
uniform float uOrbit;
uniform float3 uOrbCol;

float hash(float3 p){ p = fract(p*0.3183099 + 0.1); p *= 17.0; return fract(p.x*p.y*p.z*(p.x+p.y+p.z)); }
float hash2(float2 p){ return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
float noise(float2 p){ float2 i=floor(p); float2 f=fract(p); f=f*f*(3.0-2.0*f);
  return mix(mix(hash2(i),hash2(i+float2(1,0)),f.x), mix(hash2(i+float2(0,1)),hash2(i+float2(1,1)),f.x), f.y); }
float fbm(float2 p){ float v=0.0; float a=0.5; for(int i=0;i<5;i++){ v+=a*noise(p); p*=2.07; a*=0.5; } return v; }

float3 stars(float3 d){
  float3 c = float3(0.0);
  for(int k=0;k<3;k++){
    float s = 90.0 + float(k)*110.0;
    float3 q = d*s; float3 id = floor(q); float3 f = fract(q)-0.5;
    float h = hash(id + float(k)*13.1);
    float star = (1.0 - smoothstep(0.0, 0.08, length(f))) * step(0.965, h);
    c += star * mix(float3(0.75,0.85,1.0), float3(1.0,0.85,0.7), hash(id+3.7)) * (0.6 + 0.8*hash(id+9.1));
  }
  float neb = fbm(d.xy*2.4 + d.z*1.3);
  c += float3(0.10,0.06,0.20)*smoothstep(0.45,0.9,neb) + float3(0.02,0.05,0.12)*neb;
  return c;
}

float3 diskColor(float t){
  float3 hot = float3(1.0, 0.97, 0.88);
  float3 mid = float3(1.0, 0.62, 0.22);
  float3 cool = float3(0.55, 0.12, 0.05);
  return t < 0.35 ? mix(hot, mid, t/0.35) : mix(mid, cool, (t-0.35)/0.65);
}

// cor e cobertura do disco num ponto onde o raio atravessou o plano dele
// [armW] = quanto viram braços em espiral; [diskW] = quanto de disco já existe; [violet] = puxa as bordas para o violeta
float4 diskAt(float3 hp, float3 vel, float rIn, float rOut, float armW, float diskW, float violet){
  float rr = length(hp.xz);
  float ang = atan(hp.z, hp.x);
  float omega = 1.6/pow(rr, 1.5);
  float a = ang + uTime*omega*3.0;
  float t = (rr - rIn)/(rOut - rIn);
  float dens;
  if(uMode > 1.5 && uMode < 2.5){
    float head = mod(uTime*0.05, 6.2831);
    float along = mod(ang - head + 6.2831, 6.2831);
    float spiralR = 9.2 - along*0.95;
    float band = exp(-((rr - spiralR)/(0.25 + 0.12*along))*((rr - spiralR)/(0.25 + 0.12*along)));
    dens = band * (0.6 + 0.4*fbm(float2(along*6.0 - uTime*0.8, rr*4.0)));
    dens += 0.35*(0.5+0.5*fbm(float2(a*3.0, rr*2.0))) * (1.0 - smoothstep(0.0, 0.45, t)) * smoothstep(0.0, 0.05, t);
  } else {
    float smoothD = (0.5 + 0.5*fbm(float2(a*3.0, rr*2.4 + uTime*0.7))) * smoothstep(0.0, 0.06, t) * (1.0 - smoothstep(0.75, 1.0, t));
    float b = ang + uTime*0.18;
    float arms = sin(2.0*b + 3.2*log(rr));
    float armD = (0.25 + 0.75*smoothstep(-0.2, 0.9, arms) * (0.6 + 0.4*fbm(float2(b*4.0, rr*3.0 + uTime*0.9)))) * smoothstep(0.0, 0.05, t) * (1.0 - smoothstep(0.6, 1.0, t));
    dens = mix(smoothD, armD, armW);
  }
  dens *= diskW;
  float3 orbit = normalize(float3(-hp.z, 0.0, hp.x));
  float dop = 1.0 + 0.75*dot(orbit, -normalize(vel));
  dop = pow(max(dop, 0.15), 2.2);
  float3 c = diskColor(t) * (1.6 - t) * dop;
  if(uMode > 1.5 && uMode < 2.5) c = mix(c, float3(1.0,0.9,0.7)*dop, 0.35);
  c = mix(c, float3(0.62,0.38,1.0)*(1.5 - t)*dop, violet*smoothstep(0.15, 0.9, t));
  c = mix(c, float3(1.0,0.22,0.18)*(1.5 - t)*dop, uAlert*0.85);
  float inside = step(rIn, rr) * step(rr, rOut);
  return float4(c, clamp(dens*0.92, 0.0, 1.0) * inside);
}

half4 main(float2 fragCoord){
  float2 vUv = float2(fragCoord.x/uRes.x, 1.0 - fragCoord.y/uRes.y);
  float2 uv = (vUv - 0.5) * float2(uRes.x/uRes.y, 1.0) * 2.0;
  // estilo Evolução (modo 3): nasce pequeno, ganha disco, solta jatos e vira espiral (12 s cada fase), em laço
  float isEvo = step(2.5, uMode);
  float evo = fract(uTime/48.0)*4.0;
  float spiralStyle = step(0.5, uMode) * (1.0 - step(1.5, uMode));
  float grow = mix(1.0, smoothstep(0.0, 0.9, evo), isEvo);
  float diskW = mix(1.0, smoothstep(0.6, 1.6, evo), isEvo);
  float jetW = mix(spiralStyle, smoothstep(1.6, 2.4, evo), isEvo);
  float armW = mix(spiralStyle, smoothstep(2.6, 3.4, evo), isEvo);
  float fadeOut = isEvo * smoothstep(3.82, 4.0, evo);
  float incl = uMode < 0.5 ? 0.13 : (uMode < 1.5 ? 0.62 : (uMode < 2.5 ? 0.30 : mix(0.2, 0.6, armW)));
  float dist = uMode < 0.5 ? 15.0 : (uMode < 1.5 ? 19.0 : (uMode < 2.5 ? 16.0 : mix(40.0, 17.0, grow)));
  float sway = 0.04*sin(uTime*0.11);
  float3 ro = float3(0.0, sin(incl+sway)*dist, -cos(incl+sway)*dist);
  float3 fw = normalize(-ro);
  float3 rt = normalize(cross(float3(0,1,0), fw));
  float3 up = cross(fw, rt);
  float zoom = uMode < 1.5 ? 1.35 : 1.25;
  float3 rd = normalize(fw*zoom + rt*uv.x + up*(uv.y + 0.05));

  float rIn = 2.6;
  float rOut = uMode < 1.5 ? (uMode < 0.5 ? 9.0 : 12.0) : (uMode < 2.5 ? 10.0 : mix(9.0, 12.0, armW));
  float orbA = uTime*0.22;
  float3 orbP = float3(cos(orbA)*6.2, 0.9*sin(orbA*0.5+1.0), sin(orbA)*6.2);
  float3 orbCol = mix(uOrbCol, float3(1.0,0.25,0.25), uAlert) * 1.6;

  float3 pos = ro;
  float3 vel = rd;
  float3 h = cross(pos, vel);
  float h2 = dot(h,h);
  // o raio anda em passos; só guarda o que encontra (o desenho do disco fica para depois)
  float hits = 0.0;
  float3 hit0 = float3(0.0); float3 vel0 = float3(0.0);
  float3 hit1 = float3(0.0); float3 vel1 = float3(0.0);
  float orbStep = -1.0; float hit0Step = 1e5; float hit1Step = 1e5;
  float swallowed = 0.0;
  float glowAcc = 0.0; float orbAcc = 0.0; float jetAcc = 0.0;
  float3 orbN = float3(0.0);
  for(int i=0;i<110;i++){
    float r = length(pos);
    if(r < 1.0){ swallowed = 1.0; break; }
    if(r > 40.0) break;
    float dt = clamp(0.055*r, 0.035, 0.9);
    float py = pos.y;
    vel += (-1.5*h2*pos/pow(r,5.0))*dt;
    pos += vel*dt;
    glowAcc += exp(-(r-1.5)*2.2)*dt*0.35;
    float od = length(pos - orbP);
    orbAcc += exp(-od*od*3.0)*dt;
    if(orbStep < 0.0 && od < 0.42){ orbStep = float(i); orbN = normalize(pos - orbP); }
    float ay = abs(pos.y);
    float w = 0.18 + ay*0.07;
    float ax = length(pos.xz);
    jetAcc += step(1.2, ay) * step(ay, 16.0) * exp(-ax*ax/(w*w)) * exp(-ay*0.12) * dt;
    if(sign(pos.y) != sign(py)){
      float f = py/(py - pos.y);
      float3 hp = mix(pos - vel*dt, pos, f);
      float rr = length(hp.xz);
      if(rr > rIn && rr < rOut){
        if(hits < 0.5){ hit0 = hp; vel0 = vel; hit0Step = float(i); hits = 1.0; }
        else if(hits < 1.5){ hit1 = hp; vel1 = vel; hit1Step = float(i); hits = 2.0; }
      }
    }
  }

  float4 d0 = hits > 0.5 ? diskAt(hit0, vel0, rIn, rOut, armW, diskW, isEvo) : float4(0.0);
  float4 d1 = hits > 1.5 ? diskAt(hit1, vel1, rIn, rOut, armW, diskW, isEvo) : float4(0.0);
  // raio que acabou os passos ainda perto do buraco (rente à sombra): fica escuro, sem estrelas soltas piscando na borda
  float3 back = (swallowed > 0.5 || length(pos) < 8.0) ? float3(0.0) : stars(normalize(vel));
  // a esfera do Hélio: sólida se o raio bateu nela, na frente ou atrás do disco
  float3 orbSolid = float3(0.0); float orbA2 = 0.0;
  if(uOrbit > 0.5 && orbStep >= 0.0){
    float lit = 0.55 + 0.45*dot(orbN, normalize(float3(-orbP.x, 2.0, -orbP.z)));
    orbSolid = mix(orbCol, float3(0.85,0.95,1.0), 0.35) * (0.7+0.8*lit);
    orbA2 = 0.97;
  }
  float3 col;
  if(orbA2 > 0.0 && orbStep < hit0Step){
    col = orbSolid;
  } else if(orbA2 > 0.0 && orbStep < hit1Step){
    col = d0.rgb*d0.a + (1.0-d0.a)*orbSolid;
  } else {
    col = d0.rgb*d0.a + (1.0-d0.a)*(d1.rgb*d1.a + (1.0-d1.a)*back);
  }
  col += mix(float3(0.45,0.65,1.0), float3(0.6,0.45,1.0), isEvo) * jetAcc * mix(0.35, 0.6, isEvo) * jetW;
  col += mix(float3(1.0,0.75,0.45), float3(1.0,0.3,0.25), uAlert) * glowAcc * (swallowed > 0.5 ? 0.15 : 1.0) * (uMode < 1.5 ? 0.6 : 0.5) * mix(1.0, 0.3 + 0.7*diskW, isEvo);
  if(uMode > 1.5 && uMode < 2.5){
    float head = mod(uTime*0.05, 6.2831);
    float3 sp = float3(cos(head)*9.4, 0.0, sin(head)*9.4);
    float3 toS = sp - ro; float tS = dot(toS, rd); float3 cl = ro + rd*max(tS,0.0);
    float dd = length(cl - sp);
    col += float3(1.0,0.9,0.75) * (exp(-dd*dd*6.0)*2.2 + exp(-dd*1.6)*0.25);
  }
  col += orbCol * orbAcc * 0.75 * uOrbit;
  col = 1.0 - exp(-col*1.25);
  col *= 1.0 - fadeOut;
  col = pow(col, float3(0.92));
  // um pontilhado finíssimo (menos de um tom de cor) some com as faixas nos degradês do disco e do brilho
  col += (hash2(fragCoord + fract(uTime)*91.0) - 0.5) / 255.0;
  return half4(half3(col), 1.0);
}
"""
}

/**
 * Alisa degraus (2.4.0): onde o brilho muda de repente, mistura os vizinhos ao longo da borda. O resto da imagem passa
 * igual. É bem mais leve do que calcular vários raios de luz por ponto.
 */
internal object EdgeShader {
    const val SRC = """
uniform shader img;
float lm(float3 c){ return dot(c, float3(0.30, 0.59, 0.11)); }
half4 main(float2 p){
  float3 m = float3(img.eval(p).rgb);
  float3 nw = float3(img.eval(p + float2(-1.0,-1.0)).rgb);
  float3 ne = float3(img.eval(p + float2( 1.0,-1.0)).rgb);
  float3 sw = float3(img.eval(p + float2(-1.0, 1.0)).rgb);
  float3 se = float3(img.eval(p + float2( 1.0, 1.0)).rgb);
  float a = lm(nw); float b = lm(ne); float c = lm(sw); float d = lm(se); float e = lm(m);
  float lo = min(e, min(min(a,b), min(c,d)));
  float hi = max(e, max(max(a,b), max(c,d)));
  if(hi - lo < 0.06) return half4(half3(m), 1.0);
  float2 dir = float2(-((a+b)-(c+d)), (a+c)-(b+d));
  float cut = max((a+b+c+d)*0.03125, 0.0078);
  float k = 1.0/(min(abs(dir.x), abs(dir.y)) + cut);
  dir = clamp(dir*k, -6.0, 6.0);
  float3 r1 = 0.5*(float3(img.eval(p - dir*0.1667).rgb) + float3(img.eval(p + dir*0.1667).rgb));
  float3 r2 = r1*0.5 + 0.25*(float3(img.eval(p - dir*0.5).rgb) + float3(img.eval(p + dir*0.5).rgb));
  float l2 = lm(r2);
  return half4(half3((l2 < lo || l2 > hi) ? r1 : r2), 1.0);
}
"""
}

/** Desenha o shader numa tela escondida e entrega cada quadro como imagem da placa de vídeo. */
@RequiresApi(33)
internal class HoleGpu(private val w: Int, private val h: Int) : AutoCloseable {
    private val shader = RuntimeShader(BlackHoleShader.SRC)
    private val paint = Paint().apply { shader = this@HoleGpu.shader }
    private val reader = ImageReader.newInstance(
        w, h, PixelFormat.RGBA_8888, 3,
        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT,
    )
    private val ink = RenderNode("buraco-traco").apply {
        setPosition(0, 0, w, h)
        // 2.4.0: o anel de luz e a borda do disco saem sem serrilhado (se o celular recusar, fica como antes)
        runCatching { setRenderEffect(RenderEffect.createRuntimeShaderEffect(RuntimeShader(EdgeShader.SRC), "img")) }
            .onFailure { android.util.Log.w("HelioBuraco", "sem alisar a borda: ${it.message}") }
    }
    private val node = RenderNode("buraco").apply { setPosition(0, 0, w, h) }
    private val renderer = HardwareRenderer().apply {
        setSurface(reader.surface)
        setContentRoot(node)
    }
    // as duas últimas imagens ficam abertas: a de agora (na tela) e a de antes (ainda pode estar sendo desenhada)
    private val held = ArrayDeque<Image>()
    private val srgb = ColorSpace.get(ColorSpace.Named.SRGB)

    fun frame(time: Float, mode: Float, alert: Float, orbit: Boolean, orb: FloatArray): Bitmap? {
        shader.setFloatUniform("uRes", w.toFloat(), h.toFloat())
        shader.setFloatUniform("uTime", time)
        shader.setFloatUniform("uMode", mode)
        shader.setFloatUniform("uAlert", alert)
        shader.setFloatUniform("uOrbit", if (orbit) 1f else 0f)
        shader.setFloatUniform("uOrbCol", orb[0], orb[1], orb[2])
        ink.beginRecording().drawPaint(paint)
        ink.endRecording()
        node.beginRecording().drawRenderNode(ink)
        node.endRecording()
        renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
        val img = reader.acquireLatestImage() ?: return null
        val hb = img.hardwareBuffer
        if (hb == null) { img.close(); return null }
        val bmp = Bitmap.wrapHardwareBuffer(hb, srgb)
        hb.close()
        held.addLast(img)
        while (held.size > 2) runCatching { held.removeFirst().close() }
        return bmp
    }

    override fun close() {
        runCatching { renderer.destroy() }
        while (held.isNotEmpty()) runCatching { held.removeFirst().close() }
        runCatching { reader.close() }
    }

    companion object {
        /** Confere se o shader compila neste celular (o resultado fica guardado). */
        @Volatile private var checked: Boolean? = null
        fun works(): Boolean = checked ?: (runCatching { RuntimeShader(BlackHoleShader.SRC); true }.getOrElse {
            android.util.Log.w("HelioBuraco", "shader do buraco negro não compilou: ${it.message}")
            false
        }).also { checked = it }
    }
}
