package com.coffeelabs.monitor.ui.kit

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * A esfera do visual 2.0 (2.0.0): luz de um lado, um plasma azul que gira por dentro, a borda pegando a luz do céu e o
 * brilho de vidro, calculados ponto a ponto na placa de vídeo. Os nomes dos parâmetros não podem diferir só por um "u" na
 * frente (o Android põe esse "u" sozinho: "D" e "uD" viravam o mesmo nome e a placa recusava o desenho). As cores vêm do humor do Hélio (azul, âmbar, vermelho).
 */
internal object OrbShader {
    const val SRC = """uniform float uD;uniform float uT;uniform float uTh;uniform float3 cA;uniform float3 cB;uniform float3 cC;uniform float3 cD;uniform float3 cRim;

float h1(float2 p){p=fract(p*float2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float ns(float2 p){float2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);
return mix(mix(h1(i),h1(i+float2(1,0)),f.x),mix(h1(i+float2(0,1)),h1(i+float2(1,1)),f.x),f.y);}
float fb(float2 p){float s=0.,a=.5;for(int i=0;i<4;i++){s+=a*ns(p);p=float2x2(1.6,1.2,-1.2,1.6)*p+3.1;a*=.5;}return s;}

half4 main(float2 f){float2 q=(f/uD)*2.-1.;
  float d=length(q);
  float r=uD*.5;
  float mk=(1.-smoothstep(1.-1.6/r,1.,d));
float z=sqrt(max(0.,1.-d*d));
  float3 n=float3(q,z);
  float ca=cos(uT*.22),sa=sin(uT*.22);
float3 m=float3(n.x*ca+n.z*sa,n.y,-n.x*sa+n.z*ca);
float2 s=m.xy*1.35+float2(m.z*.9,uT*.05);
  float w1=fb(s*1.3+uT*.05);
  float w=fb(s*1.8+w1*2.1+float2(0.,uT*.09));
float li=max(0.,dot(n,normalize(float3(-.48,-.62,.62))));
float3 c=mix(cD,cC,smoothstep(0.,.62,li));
  c=mix(c,cB,smoothstep(.45,.95,li)*.92);
c+=cB*smoothstep(.30,.95,w)*(.34+.50*uTh)*(.25+.75*z);
c+=cA*pow(max(0.,1.-abs(w-.55)*5.),3.)*(.07+.34*uTh)*z;
float fres=pow(1.-z,2.6);c+=mix(cB,cRim,.5)*fres*(.42+.45*max(0.,dot(n,normalize(float3(.72,-.35,.1)))));
c+=cA*pow(max(0.,dot(n,normalize(float3(-.42,-.56,.72)))),26.)*.95;
c+=cB*pow(max(0.,dot(n,normalize(float3(.55,.62,.35)))),5.)*.24;

c=clamp(c,0.,1.);
  return half4(half3(c*mk),mk);}
"""
}

@RequiresApi(33)
internal class OrbBall {
    private val shader = RuntimeShader(OrbShader.SRC)
    private val brush = ShaderBrush(shader)

    /** [tones] = do brilho ao fundo (os cinco de [com.coffeelabs.monitor.ui.theme.Helio.orb]); [think] 0..1 agita o plasma. */
    fun draw(scope: DrawScope, time: Float, think: Float, tones: List<Color>, rim: Color) = with(scope) {
        val d = size.minDimension
        if (d < 1f) return@with
        shader.setFloatUniform("uD", d)
        shader.setFloatUniform("uT", time)
        shader.setFloatUniform("uTh", think)
        set("cA", tones[1]); set("cB", tones[2]); set("cC", tones[3]); set("cD", tones[4]); set("cRim", rim)
        drawRect(brush, topLeft = Offset.Zero, size = Size(d, d))
    }

    private fun set(name: String, c: Color) = shader.setFloatUniform(name, c.red, c.green, c.blue)
}

internal object OrbGpu {
    @Volatile private var broken = false

    /** Uma esfera nova, ou null se este celular não der conta (Android 12 ou mais antigo, ou shader recusado). */
    fun make(): Any? {
        if (Build.VERSION.SDK_INT < 33 || broken) return null
        return runCatching { OrbBall() }.getOrElse {
            broken = true
            android.util.Log.w("HelioEsfera", "esfera 2.0 não compilou: ${it.message}")
            null
        }
    }
}
