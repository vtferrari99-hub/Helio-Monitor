package com.coffeelabs.monitor.ui.kit

/**
 * Os céus do visual 2.0 (2.0.0), em AGSL: cada ponto da tela é calculado na placa de vídeo a cada quadro. As medidas são
 * em dp ([uDp] = largura da tela; 390 num celular comum). 2.4.0: na tela larga (Fold aberto) o assunto cresce só um
 * pouco (bs) e sobra mais céu em volta, em vez de tudo sair 2,3 vezes maior. Um programa por céu, para cada um caber no
 * limite do Android. [uP] = balanço da câmera; [uZ] = onde a esfera está (o reflexo dela na água); [uAl] = alerta (vermelho).
 */
internal object SkyShaders {
    private const val COMMON = """
uniform float2 uRes;uniform float2 uP;uniform float2 uZ;uniform float uT;uniform float uAl;uniform float uDp;
float bs(){return min(uDp,390.+(uDp-390.)*.30);}
float2 R(){return float2(uDp,uDp*uRes.y/uRes.x);}
float sq(float x){return x*x;}
float h1(float2 p){p=fract(p*float2(123.34,456.21));p+=dot(p,p+45.32);
  return fract(p.x*p.y);}
float ns(float2 p){float2 i=floor(p),f=fract(p);f=f*f*f*(f*(f*6.-15.)+10.);
return mix(mix(h1(i),h1(i+float2(1,0)),f.x),mix(h1(i+float2(0,1)),h1(i+float2(1,1)),f.x),f.y);}
float fb(float2 p){float s=0.,a=.5;
  for(int i=0;i<6;i++){s+=a*ns(p);p=float2x2(1.6,1.2,-1.2,1.6)*p+3.1;a*=.5;}
  return s;}
float stars(float2 p,float s,float th){float2 c=floor(p/s),f=p/s-c;
  float h=h1(c);
  if(h<th)return 0.;
float2 o=float2(h1(c+7.),h1(c+13.))*.7+.15;
  float d=length(f-o)*s;
  float m=(h-th)/(1.-th);
return (1.-smoothstep(0.,.5+m*1.1,d))*(.45+.55*m)*(.75+.25*sin(uT*(.6+m)+h*60.));}

"""
    private const val DAY = """float3 day(float2 p){float2 u=p/R();
  float3 c=mix(float3(.10,.33,.72),float3(.27,.55,.88),smoothstep(0.,.55,u.y));
c=mix(c,float3(.60,.79,.96),smoothstep(.45,1.,u.y));
float d=length(p-float2(.82,.15)*R());c+=float3(1.,.93,.75)*(exp(-d*8.58/bs())*.55+(1.-smoothstep(.0390*bs(),.0420*bs(),d)));
float2 q=p/bs()*float2(1.5,3.4)+float2(uT*.014,0.)+uP*.003;
  float k=fb(q+fb(q*1.7)*.8);
c=mix(c,float3(.94,.97,1.),smoothstep(.52,.86,k)*smoothstep(.05,.7,u.y)*.55);
  return c;}
half4 main(float2 f){float2 p=f*uDp/uRes.x;
  float3 c=day(p);
float lum=dot(c,float3(.3,.55,.15));
  c=mix(c,float3(lum*1.25+.035,lum*.22,lum*.24),uAl*.85);
c+=(h1(f+fract(uT))-.5)*.006;
  return half4(half3(clamp(c,0.,1.)),1.);}
"""
    private const val DUSK = """float3 dusk(float2 p){float2 u=p/R();
  float hz=.72;
  float y=u.y;
  float w=0.;
if(y>hz){float e=(y-hz)/(1.-hz);y=hz-(y-hz)*.9;w=smoothstep(0.,.05,e);u.x+=bs()/uDp*(ns(float2(u.x*7.*uDp/bs(),e*34.-uT*.9))-.5)*(.05+.16*e);y+=(ns(float2(u.x*5.*uDp/bs()+9.,e*50.+uT*.7))-.5)*.05;}
float3 c=mix(float3(.09,.05,.16),float3(.42,.15,.24),smoothstep(0.,.42,y));
c=mix(c,float3(.93,.45,.20),smoothstep(.34,.72,y));
float2 s=float2(.5,.665);
  float d=length((float2(u.x,y)-s)*R())/bs();
c+=float3(1.,.62,.28)*exp(-d*7.)*.55;
  c=mix(c,float3(1.,.86,.6),(1.-smoothstep(.1,.105,d))*(1.-w*.55));
float2 q=float2(u.x*uDp/bs(),y)*float2(2.,8.)+float2(uT*.01,0.)+uP*.002;
  float k=fb(q);
c=mix(c,float3(.30,.10,.22),smoothstep(.5,.8,k)*.5*(1.-w));
c+=float3(.9,.8,.9)*stars(p,30.,.9)*(1.-smoothstep(0.,.35,u.y))*.6;
c*=mix(float3(1.),float3(.60,.52,.62),w);
  return c;}
half4 main(float2 f){float2 p=f*uDp/uRes.x;
  float3 c=dusk(p);
float lum=dot(c,float3(.3,.55,.15));
  c=mix(c,float3(lum*1.25+.035,lum*.22,lum*.24),uAl*.85);
c+=(h1(f+fract(uT))-.5)*.006;
  return half4(half3(clamp(c,0.,1.)),1.);}
"""
    private const val NIGHT = """float3 moon(float2 p,float2 m,float r,float3 c,float a){float2 q=(p-m)/r;
  float d=length(q);
c+=float3(.45,.60,1.)*(exp(-d*.55)*.26+exp(-d*.16)*.10)*a;
if(d<1.05){float z=sqrt(max(0.,1.-d*d));
  float3 s=float3(.90,.93,1.)*(.55+.45*z);
s*=.74+.42*fb(q*2.1+fb(q*3.3+2.)*1.2+4.);s*=1.-.20*smoothstep(.46,.70,fb(q*1.5+float2(9.3,2.1)));
  c=mix(c,s,(1.-smoothstep(.97,1.03,d))*a);}
  return c;}
float3 night(float2 p){float H=R().y,W=R().x,hz=.70*H;
  float2 m=float2(.80*W,.165*H)+uP*.35;
  float3 c;
if(p.y<hz){float y=p.y/hz;
  c=mix(float3(.010,.018,.050),float3(.030,.085,.215),y*y);
c+=float3(.85,.92,1.)*(stars(p+uP*.15,24.,.76)*.75+stars(p+uP*.4+50.,50.,.70))*(1.-y*.75);
c=moon(p,m,.072*bs(),c,1.);
float hill=hz-10.-(26.+12.*step(500.,uDp))*fb(float2(p.x*.011+uP.x*.004,2.))-8.*ns(float2(p.x*.05,1.));
c=mix(c,float3(.010,.020,.050),smoothstep(hill-1.,hill+1.,p.y));}
else{float e=(p.y-hz)/(H-hz);
  c=mix(float3(.022,.060,.150),float3(.006,.010,.028),sqrt(e));
float n=ns(float2(p.x*.045/(e+.22),e*60.-uT*1.1)),n2=ns(float2(p.x*.11/(e+.25)+4.,e*110.+uT*.9));
float spread=(18.+90.*e)*bs()/390.;
  float g=exp(-sq((p.x-m.x)/spread));c+=float3(.62,.76,1.)*g*smoothstep(.50,.92,n*.6+n2*.4)*(1.-e*.65)*1.1;
float z=exp(-sq((p.x-uZ.x)/((40.+110.*e)*bs()/390.)));c+=float3(.10,.28,.85)*z*(.10+.5*smoothstep(.45,.9,n))*(1.-e)*.8;
c+=float3(.10,.2,.45)*exp(-e*26.)*.5;}
return c;}
half4 main(float2 f){float2 p=f*uDp/uRes.x;
  float3 c=night(p);
float lum=dot(c,float3(.3,.55,.15));
  c=mix(c,float3(lum*1.25+.035,lum*.22,lum*.24),uAl*.85);
c+=(h1(f+fract(uT))-.5)*.006;
  return half4(half3(clamp(c,0.,1.)),1.);}
"""
    private const val SPACE = """float3 space(float2 p){float W=R().x,H=R().y;
  float2 q=float2((p.x-.5*W)/bs()+.5,(p.y-.5*H)/bs()+1.08);
  float2 w=q*1.5+uP*.0012;
float a=fb(w+float2(uT*.006,0.)),b=fb(w*1.9+a*1.7+5.),d=fb(w*3.4+b*1.4+11.);
float band=exp(-sq((q.y-.62-.45*(q.x-.5))*1.9));
float3 c=float3(.006,.009,.024);
c+=mix(float3(.05,.13,.42),float3(.30,.13,.46),smoothstep(.35,.65,b))*pow(b,1.6)*band*1.35;
c+=float3(.75,.55,.50)*pow(max(0.,b*d-.16),1.5)*band*1.9;c*=1.-.6*smoothstep(.48,.74,d)*band;
c+=float3(.88,.93,1.)*(stars(p+uP*.12,15.,.86)*.55+stars(p+uP*.3+30.,31.,.86)*.85+stars(p+uP*.7+80.,92.,.80)*1.25);
float R=1.75*W;
  float2 o=float2(.42*W,.775*H+R)+uP*.5;
  float l=length(p-o);
  float k=l-R;
float s=exp(-sq((p.x-.70*W)/(.30*W)));
float3 c0=c;float kn=min(k,0.);float kp=max(k,0.);float3 g=float3(.008,.014,.034)+float3(.05,.16,.42)*exp(kn*.022)*(.35+s)+float3(.9,.75,.55)*exp(kn*.16)*s*.7;
g+=float3(.02,.04,.08)*fb(p*.02+fb(p*.05));
c0+=float3(.16,.42,1.)*exp(-kp*.040)*(.25+.75*s)+float3(1.,.85,.62)*exp(-length(p-float2(.70*W,.775*H+.02*W))*7.8/bs())*s*.75;
return mix(g,c0,smoothstep(-.55,.55,k));}
half4 main(float2 f){float2 p=f*uDp/uRes.x;
  float3 c=space(p);
float lum=dot(c,float3(.3,.55,.15));
  c=mix(c,float3(lum*1.25+.035,lum*.22,lum*.24),uAl*.85);
c+=(h1(f+fract(uT))-.5)*.006;
  return half4(half3(clamp(c,0.,1.)),1.);}
"""
    private const val RAIN = """float3 rain(float2 p){float2 u=p/R();
  float2 q=p/bs()*float2(1.6,2.7)+uP*.003;
float a=fb(q+float2(uT*.030,0.)),k=fb(q*1.3+a*1.6+float2(uT*.045,3.));
float3 c=mix(float3(.018,.028,.060),float3(.10,.14,.24),smoothstep(.3,.8,k)*(1.-u.y*.55));
float cyc=floor(uT/7.),tt=fract(uT/7.)*7.;
  float fl=exp(-sq((tt-3.)*1.5));
float2 L=float2(.2+.6*h1(float2(cyc,2.)),.18+.16*h1(float2(cyc,5.)));
c+=float3(.42,.52,.92)*fl*exp(-length((u-L)*float2(1.,1.7))*3.6)*smoothstep(.22,.8,k)*1.5;
c+=float3(.85,.9,1.)*stars(p,40.,.9)*(1.-smoothstep(.25,.45,k))*(1.-smoothstep(.1,.5,u.y));
float hz=.80;
  if(u.y>hz){float3 c0=c;
  float e=(u.y-hz)/(1.-hz);
  c=mix(c*.8+float3(.02,.04,.09),float3(.012,.02,.045),e*.7);
float z=exp(-sq((p.x-uZ.x)/((70.+60.*e)*bs()/390.)));c+=float3(.08,.22,.65)*z*(1.-e)*.45;
float2 g=float2(p.x/46.,(u.y-hz)*R().y/20.);g.x+=17.*h1(float2(floor(g.y),2.));
  float2 ci=floor(g);
  float ph=fract(uT*(.55+.5*h1(ci+3.))+h1(ci));
  float2 f=g-ci-.5-(float2(h1(ci+1.),h1(ci+5.))-.5)*.5;
float r=length(f);c+=float3(.4,.55,.9)*(1.-smoothstep(0.,.06,abs(r-ph*.26)))*(1.-ph)*.30*step(.45,h1(ci+floor(uT*(.55+.5*h1(ci+3.))+h1(ci))));
  c=mix(c0,c,smoothstep(0.,.10,e));}
for(int i=0;i<3;i++){float n=float(i);
  float s=22.-n*5.;
  float2 r=float2(p.x+p.y*.10+uP.x*n*.2,p.y);
  float cx=floor(r.x/s);
float h=h1(float2(cx,n+3.));
  float len=210.+n*60.;
  float y=fract(r.y/len-uT*(1.9+h*.7-n*.35)+h*9.);
float x=abs(fract(r.x/s)-.2-.6*h1(float2(cx,n+9.)))*s;
c+=float3(.55,.68,.95)*(1.-smoothstep(0.,.95-n*.2,x))*smoothstep(.80,1.,y)*(.34-n*.08);}
return c;}
half4 main(float2 f){float2 p=f*uDp/uRes.x;
  float3 c=rain(p);
float lum=dot(c,float3(.3,.55,.15));
  c=mix(c,float3(lum*1.25+.035,lum*.22,lum*.24),uAl*.85);
c+=(h1(f+fract(uT))-.5)*.006;
  return half4(half3(clamp(c,0.,1.)),1.);}
"""

    fun source(sky: Look2Logic.Sky): String = COMMON + when (sky) {
        Look2Logic.Sky.DAY -> DAY
        Look2Logic.Sky.DUSK -> DUSK
        Look2Logic.Sky.NIGHT -> NIGHT
        Look2Logic.Sky.SPACE -> SPACE
        Look2Logic.Sky.RAIN -> RAIN
    }
}
