precision mediump float;
varying vec2 uv;
varying float bevel;
uniform sampler2D emblem;
uniform vec2 logoBox;
uniform float focus;
uniform float passKind;
float band(float x,float center,float width){ float k=(x-center)/width;return exp(-k*k); }
void main(){
 float t=uv.y,x=uv.x;
 if(passKind<.5){gl_FragColor=vec4(.005,.010,.038,bevel*.83);return;}
 if(passKind>1.5){gl_FragColor=vec4(.01,.39,1.,bevel*focus*.95);return;}
 float sheen=band(t,.085,.15)*(.70+.32*band(x,.30,.48));
 float floor=band(t,.955,.12);
 float flare=.23*band(x,.12,.19)+.41*band(x,.73,.22);
 vec3 c=vec3(.024,.034,.060)+vec3(.15,.22,.33)*(.26*sheen+.16*floor)+vec3(.067,.08,.14)*flare*.30;
 c+=focus*vec3(.01,.039,.133)*(.55+.48*sheen);
 c*= smoothstep(-.14,.30,bevel);
 // A thin highlight is confined to the hand-shaped bevel, not a flat border.
 float edge=band(bevel,.44,.115);
 float line=band(bevel,.59,.094);
 float antenna=band(bevel,.62,.15);
 float atTop=.5+.50*band(t,.10,.23);
 c+=vec3(.52,.64,.82)*edge*(.60*sheen+.24*floor+.13)*(1.-focus*.91);
 c+=vec3(.003,.30,1.)*antenna*focus*(.76+.24*atTop);
 c+=vec3(.84,.97,1.0)*line*focus*.93;
 c+=vec3(.014,.21,.71)*focus*(band(t,.09,.058)+band(t,.93,.065))*.33;
 vec2 l=(uv-vec2(.5,.51))/logoBox+vec2(.5,.5);
 if (l.x>=0. && l.x<=1. && l.y>=0. && l.y<=1. && bevel>.95){
   vec4 mark=texture2D(emblem,l);
   c=mark.rgb+c*(1.-mark.a);
 }
 gl_FragColor=vec4(clamp(c,0.,1.),1.);
}
