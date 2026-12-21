attribute vec3 point;
attribute vec2 meta;
varying vec2 uv;
varying vec2 pixel;
void main(){
 uv=meta; pixel=point.xy;
 gl_Position=vec4(point.x/960.-1.,1.-point.y/540.,.39+.007*point.z,1.);
}
