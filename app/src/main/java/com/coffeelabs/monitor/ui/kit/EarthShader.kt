package com.coffeelabs.monitor.ui.kit

/**
 * A Terra do chat Earth (2.5.0) em AGSL: o mapa e as luzes da NASA, as nuvens, o sol na posição de agora, a borda da
 * atmosfera e o céu com estrelas. De perto entra o mosaico (sMos): em cima o mapa de dia, embaixo o da noite, com os
 * blocos nítidos em volta do centro da tela ([EarthMap]). As medidas dos nomes: kFull = tela em px; kCen/kRai = centro
 * e raio da Terra em px; kDen = px por dp; kWin = canto da janela de blocos e quantos blocos dão a volta no mundo.
 */
internal object EarthShader {

    /** Leitura Catmull-Rom em 5 toques: aproxima sem borrar. O AGSL não aceita passar uma imagem para função, então sai uma por imagem. */
    private fun sharp(img: String) = """
float3 cr$img(float2 p){float2 c=floor(p-.5)+.5,f=p-c;float2 w0=f*(-.5+f*(1.-.5*f)),w1=1.+f*f*(-2.5+1.5*f),w2=f*(.5+f*(2.-1.5*f)),w3=f*f*(-.5+.5*f);
float2 w=w1+w2;float2 a=c-1.,b=c+w2/w,d=c+2.;
float k0=w.x*w0.y,k1=w0.x*w.y,k2=w.x*w.y,k3=w3.x*w.y,k4=w.x*w3.y;
float3 s=float3($img.eval(float2(b.x,a.y)).rgb)*k0+float3($img.eval(float2(a.x,b.y)).rgb)*k1+float3($img.eval(b).rgb)*k2+float3($img.eval(float2(d.x,b.y)).rgb)*k3+float3($img.eval(float2(b.x,d.y)).rgb)*k4;
return clamp(s/(k0+k1+k2+k3+k4),0.,1.);}
"""

    /** Imagem maior que a tela: média de 4 pontos, para a borda do globo não cintilar. */
    private fun soft(img: String) = """
float3 sf$img(float2 p,float r){float2 a=float2(r,r*.4),b=float2(-r*.4,r);
return .25*float3($img.eval(p+a).rgb+$img.eval(p-a).rgb+$img.eval(p+b).rgb+$img.eval(p-b).rgb);}
"""

    val SRC = """
uniform shader sDia;uniform shader sNoi;uniform shader sNuv;uniform shader sNeb;uniform shader sBri;uniform shader sMos;
uniform float2 kFull;uniform float2 kCen;uniform float2 kDiaT;uniform float2 kNoiT;uniform float2 kNuvT;uniform float2 kNebT;uniform float2 kBriT;uniform float2 kPar;
uniform float kRai;uniform float kDen;uniform float kDri;uniform float kReal;uniform float kNub;uniform float kZoo;uniform float kMag;
uniform float3 kFwd;uniform float3 kRig;uniform float3 kUpp;uniform float3 kSol;uniform float4 kWin;uniform float2 kGra;
float ss(float a,float b,float x){float t=clamp((x-a)/(b-a),0.,1.);return t*t*(3.-2.*t);}
float3 tone(float3 v){v=1.-exp(-v*1.35);return pow(clamp(v,0.,1.),float3(1./1.08));}
float h1(float2 p){p=fract(p*float2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float3 star(float2 p,float cell,float lim,float r){float2 q=p/cell,i=floor(q),f=fract(q)-.5;float a=h1(i);if(a<lim)return float3(0.);
float2 o=float2(h1(i+7.1),h1(i+3.7))-.5;float d=length(f-o*.7)*cell;float k=(a-lim)/(1.-lim);
return mix(float3(1.,.90,.78),float3(.78,.86,1.),h1(i+1.3))*exp(-d*d/(r*r))*(.25+.75*k);}
${sharp("sDia")}${sharp("sNoi")}${sharp("sMos")}${soft("sDia")}${soft("sNoi")}
float3 sky(float2 fc,float2 s,float rr){float2 p=fc/kDen;float as=kFull.x/kFull.y;float2 w=(fc+kPar*.35*kDen)/kFull;w=(w-.5)*.92+.5;
if(as<.7)w.x=(w.x-.5)*as/.86+.62;
float3 n=float3(sNeb.eval(w*kNebT).rgb);n=n/(1.+1.1*max(n.r,max(n.g,n.b)));float3 c=n*n*1.45+n*.10;
c+=star(p+kPar*.5,17.,.80,.62)*.75+star(p+kPar*.8+91.,46.,.80,.95);
float h=max(rr-1.,0.)*kRai/kDen;float2 sp=float2(dot(kSol,kRig),dot(kSol,kUpp));
float ang=dot(s,sp)/max(.001,rr)/max(.001,length(sp));float lit=mix(1.,.28+.72*clamp(.5+.5*ang,0.,1.),kReal);
return c+tone(lit*(float3(.85,.48,.18)*exp(-h/1.8)+float3(.40,.16,.04)*exp(-h/7.)+float3(.12,.03,.01)*exp(-h/30.)));}
float3 land(float3 q,float3 dir){
float lat=asin(clamp(q.z,-1.,1.)),lon=atan(q.y,q.x);float2 w=float2(lon/6.2831853+.5,.5-lat/3.14159265);float view=max(-dot(q,dir),0.);
float sq=max(sqrt(view),.22);float fo=kDiaT.x/6.2831853/kRai/sq,fn=kNoiT.x/6.2831853/kRai/sq;
float3 c=fo<1.?crsDia(w*kDiaT):sfsDia(w*kDiaT,fo*.27);
float3 nt=fn<1.?crsNoi(w*kNoiT):sfsNoi(w*kNoiT,fn*.27);
float gl=max(0.,float(sBri.eval(w*kBriT).r)-.10);
float vk=ss(.16,.40,view);
if(kWin.w>.5&&vk>0.&&abs(lat)<1.48){
float2 m=float2(w.x,.5-log(tan(.78539816+lat*.5))/6.2831853);float2 r=m*kWin.z-kWin.xy;r.x-=kWin.z*floor(r.x/kWin.z);
if(r.x<kGra.x&&r.y>=0.&&r.y<kGra.y){float2 e=min(r,kGra-r);if(kWin.y<=0.)e.y=max(e.y,kGra.y-r.y);
float k=vk*ss(0.,.10,min(e.x,e.y));float2 a=r*512.;float2 b=a+float2(0.,kGra.y*512.);
if(k>0.){float3 md=kMag>1.05?crsMos(a):float3(sMos.eval(a).rgb);float3 mn=kMag>1.05?crsMos(b):float3(sMos.eval(b).rgb);c=mix(c,md,k);nt=mix(nt,mn,k);}}}
c=pow(c,float3(1.85));nt=pow(nt,float3(2.1));
float2 cu=float2(fract(w.x+kDri),w.y);float cl=clamp((float(sNuv.eval(cu*kNuvT).r)-.10)/.86,0.,1.)*kNub;
float sh=float(sNuv.eval((cu+float2(.0012,-.0006))*kNuvT).r)*kNub;
float3 sun=normalize(mix(normalize(-kFwd+kUpp*.45-kRig*.35),kSol,kReal));
float nd=dot(q,sun),dl=ss(-.08,.18,nd);float lit=max(nd,0.)*.9+.1*dl;
float mar=1.-ss(-.004,.016,c.r-c.b*.8);float3 su=c*(1.-.45*sh);
float3 hv=normalize(sun-dir);su+=mar*(1.-cl)*pow(max(dot(q,hv),0.),48.)*float3(.55,.48,.38)*.30;
su=mix(su,float3(.92,.93,.96),cl);
float du=ss(-.12,0.,nd)*(1.-ss(0.,.16,nd));
float3 col=lit*su*2.8+du*float3(.30,.10,.025)*(.45+.55*cl+c.g*1.2)*kReal;
float ni=1.-ss(-.12,.02,nd);float cv=1.-.82*cl;float lg=1.-ss(1.,4.5,kZoo);
col+=ni*cv*(nt*(1.+1.1*lg)*float3(2.3,1.55,.92)+gl*(.16+.42*lg)*float3(1.,.55,.20));
col+=ni*(c*.17*float3(.62,.85,1.15)+cl*float3(.010,.013,.022)+float3(.0012,.002,.006));
float rim=pow(1.-view,7.);col+=rim*mix(1.,clamp(.30+.70*ss(-.3,.4,nd),0.,1.),kReal)*float3(.62,.30,.09);
return tone(col);}
half4 main(float2 fc){
float2 s=(fc-kCen)/kRai;s.y=-s.y;float t=tan(asin(1./6.6));float3 dir=normalize(kFwd+s.x*t*kRig+s.y*t*kUpp);float3 cam=-kFwd*6.6;
float b=dot(cam,dir),disc=b*b-(6.6*6.6-1.);float rr=length(s),edge=clamp((1.-rr)*kRai+.5,0.,1.);
float3 a=float3(0.),c=float3(0.);
if(edge<1.)a=sky(fc,s,rr);
if(edge>0.)c=land(normalize(cam+dir*(-b-sqrt(max(disc,0.)))),dir);
c=mix(a,c,edge);c+=(h1(fc)-.5)/255.;return half4(half3(c),1.);}
"""
}
