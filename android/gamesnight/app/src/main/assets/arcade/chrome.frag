precision mediump float;
varying vec2 uv; varying vec2 pixel;
uniform sampler2D chromeMap;
uniform float focusX;
float band(float x,float center,float width){float d=(x-center)/width; return exp(-d*d);}
void main(){
 float t=uv.y;
 vec3 c=texture2D(chromeMap,uv).rgb;
 float f=band(pixel.x,focusX,222.)*(.46*band(t,.11,.13)+.71*band(t,.79,.11));
 c+=vec3(.015,.34,.91)*f;
 c+=vec3(.18,.63,1.)*band(pixel.x,focusX,96.)*(.15*band(t,.061,.057)+.23*band(t,.785,.060)+.27*band(t,.847,.018));
 gl_FragColor=vec4(clamp(c,0.,1.),1.);
}
