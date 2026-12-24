/** GLSL for the black hole (one ray per pixel) and for blocks. The ray maths is explained in SYSTEM-DESIGN.md. */
export const SCREEN_VERT = `precision highp float;in vec3 position;out vec2 q;void main(){q=position.xy;gl_Position=vec4(position.xy,0.,1.);}`;
export const COPY_FRAG = `precision highp float;in vec2 q;out vec4 o;uniform sampler2D t;void main(){o=texture(t,q*.5+.5);}`;
export const HOLE_FRAG = `precision highp float;precision highp int;in vec2 q;out vec4 o;
uniform vec3 cam,star;uniform mat3 bas;uniform vec2 tn;uniform float K,time,seed,glow,cap,gas,starOn,alt;uniform int steps;
float hs(vec3 p){p=fract(p*vec3(.1031,.1030,.0973));p+=dot(p,p.yzx+33.33);return fract((p.x+p.y)*p.z);}
float vn(vec3 p){vec3 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(mix(hs(i),hs(i+vec3(1,0,0)),f.x),mix(hs(i+vec3(0,1,0)),hs(i+vec3(1,1,0)),f.x),f.y),mix(mix(hs(i+vec3(0,0,1)),hs(i+vec3(1,0,1)),f.x),mix(hs(i+vec3(0,1,1)),hs(i+vec3(1,1,1)),f.x),f.y),f.z);}
// Square stars on the faces of a cube
vec3 sky(vec3 d,float g){vec3 d0=d;if(alt>.5)d=d.zxy*vec3(-1.,1.,1.);vec3 a=abs(d),c=vec3(0);vec2 u;float f;
 if(a.x>a.y&&a.x>a.z){u=d.yz/a.x;f=d.x>0.?0.:1.;}else if(a.y>a.z){u=d.xz/a.y;f=d.y>0.?2.:3.;}else{u=d.xy/a.z;f=d.z>0.?4.:5.;}
 for(int i=0;i<2;i++){float N=i==0?16.:44.;vec2 s=u*N,id=floor(s);float h=hs(vec3(id,f+float(i)*7.));
  if(h>(i==0?.86:.9)){float k=hs(vec3(id.yx,f+3.)),z=i==0?.07+.1*k:.13;vec2 m=abs(fract(s)-.5-.3*(vec2(k,hs(vec3(id,9.+f)))-.5));
   if(max(m.x,m.y)<z)c+=mix(vec3(1.,.72,.5),vec3(.6,.8,1.),hs(vec3(id,f+5.)))*(i==0?1.6:.6);}}
 vec3 dq=(floor(d*26.)+.5)/26.;float b=exp(-pow(dot(dq,normalize(vec3(.45,.8,-.35)))*2.3,2.));
 float m=.35+.5*vn(dq*3.1+4.)+.4*vn(dq*7.+9.)+.12*hs(floor(d*26.)+40.);
 c+=b*m*m*mix(vec3(.17,.08,.32),vec3(.07,.22,.34),smoothstep(.3,.7,vn(dq*2.2+20.)))*.8;
 if(alt>.5)c=c.brg*vec3(1.25,1.,.9);
 if(starOn>.5)c+=vec3(.25,1.3,1.25)*3.*smoothstep(.99895,.99925,dot(d0,star));
 return c*clamp(g*g,.22,cap);}
vec3 heat(float t){return t<1.?mix(vec3(.5,.04,.01),vec3(1.,.33,.06),clamp(t*1.6-.6,0.,1.)):t<1.7?mix(vec3(1.,.33,.06),vec3(1.,.82,.52),(t-1.)/.7):mix(vec3(1.,.82,.52),vec3(.62,.82,1.),clamp((t-1.7)/1.1,0.,1.));}
// The gas disk: rings of blocks, each ring at its true orbital speed
vec4 disk(vec3 p,float E,float Lz,float Ec,float far){float r=length(p.xz);if(r<3.||r>9.5)return vec4(0);
 float R=floor(r*4.),rc=(R+.5)/4.,om=sqrt(.5/(rc*rc*rc)),n=floor(rc*22.),a=fract((atan(p.z,p.x)+om*time)/6.28318+1.)*n;
 float h=hs(vec3(R,floor(a),3.)),h2=hs(vec3(R,1.,8.));vec2 e=abs(vec2(fract(r*4.),fract(a))-.5);
 float gap=mix(1.,smoothstep(.5,.4,max(e.x,e.y))*.75+.25,exp(-far*.09));
 float ut=1./sqrt(1.-1.5/r),g=Ec/(ut*(E-om*Lz));float T=2.15*pow(3./r,.8)*g;
 float edge=smoothstep(9.5,7.,r);float I=(.25+1.1*h*h+.45*h2)*pow(3./r,1.7)*clamp(g*g*g,.05,cap)*1.9*gap;
 return vec4(heat(T)*I,clamp((.55+.45*h)*edge*1.15-(h<.1?.45:0.),0.,1.));}
void main(){vec3 n1=normalize(bas*vec3(q*tn,-1.));float r=length(cam);vec3 e=cam/r;float be=sqrt(1./r);
 // Camera frame -> frame falling from rest (rain frame), by boosting with the hover speed
 vec3 w=e*be*K;float w2=min(dot(w,w),.9985);w*=sqrt(w2/max(dot(w,w),1e-6));float ga=1./sqrt(1.-w2);vec3 p1=-n1;float wp=dot(w,p1);
 vec3 pr=(p1/ga+w*(1.+ga/(1.+ga)*wp))/(1.+wp);float Er=ga*(1.+wp);vec3 n=-pr;
 // Light path in raindrop coordinates: one line, valid on both sides of the horizon
 vec3 x=cam,v=n+be*e;float E=1.+be*dot(n,e),Ec=1./Er;vec3 L=cross(x,v);float h2=dot(L,L);
 vec3 col=vec3(0);float tr=1.,gone=0.,lim=max(22.,r*1.15);
 for(int i=0;i<steps;i++){float r0=length(x);
  if(r0<1.&&dot(x,v)<0.){gone=1.;break;}if(r0>lim&&dot(x,v)>0.)break;
  float dt=r0*(r0<4.?.075:.11)/max(1.,length(v)*.6);if(r0>4.)dt=min(dt,max(.12,abs(x.y)*.8+.25));
  vec3 vh=v-x*(.75*h2/pow(r0,5.)*dt),x1=x+vh*dt;float r1=length(x1);v=vh-x1*(.75*h2/pow(r1,5.)*dt);
  if(gas>.5&&x.y*x1.y<0.){vec3 h=mix(x,x1,x.y/(x.y-x1.y));vec4 d=disk(h,E,-L.y,Ec,length(h-cam));col+=tr*d.rgb*d.a;tr*=1.-d.a;if(tr<.03)break;}
  float rr=length(x1.xz);if(gas>.5&&rr>2.9&&rr<9.)col+=tr*vec3(1.,.38,.12)*exp(-abs(x1.y)*5.)*dt*glow*.09*pow(3./rr,2.);
  x=x1;if(i==steps-1&&r1<2.5)gone=1.;}
 if(gone<.5)col+=tr*sky(normalize(v),Ec/max(E,.02));
 col=1.-exp(-col*1.35);col=pow(col,vec3(.88));o=vec4(col+(hs(vec3(gl_FragCoord.xy,seed))-.5)/200.,1);}`;
export const BLOCK_VERT = `precision highp float;in vec3 position,normal,c,s;in vec4 k;
uniform mat4 modelViewMatrix,projectionMatrix;uniform vec3 sd,li;uniform float st;out vec3 C;
void main(){vec3 p=(modelViewMatrix*vec4(c+position*s,1.)).xyz,o0=modelViewMatrix[3].xyz,d=p-o0;float a=dot(d,sd);d=(d-sd*a)/sqrt(st)+sd*a*st;p=o0+d;
 vec3 N=normalize(mat3(modelViewMatrix)*normal);float l=.5+.6*max(dot(N,li),0.)+.22*max(N.y,0.)+.28*max(N.z,0.);C=k.rgb*mix(l,1.25,k.a);
 gl_Position=projectionMatrix*vec4(p,1.);}`;
export const BLOCK_FRAG = `precision highp float;in vec3 C;out vec4 o;uniform vec4 ti;void main(){o=vec4(C*ti.rgb,ti.a);}`;
