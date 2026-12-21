attribute vec3 point; attribute vec2 meta;
uniform vec4 topCorners; uniform vec4 bottomCorners;
varying vec2 uv; varying float bevel;
void main(){
 uv=point.xy; bevel=meta.x;
 vec2 a=topCorners.xy,b=topCorners.zw,c=bottomCorners.xy,d=bottomCorners.zw;
 vec2 ab=b-d,ac=c-d,q=a-b-c+d;
 float det=ab.x*ac.y-ab.y*ac.x;
 float gx=(q.x*ac.y-ac.x*q.y)/det, gy=(ab.x*q.y-q.x*ab.y)/det;
 float w=1.+point.x*gx+point.y*gy;
 vec2 p=a+point.x*(b*(1.+gx)-a)+point.y*(c*(1.+gy)-a);
 gl_Position=vec4(p.x/960.-w,w-p.y/540.,(.1+.008*point.z)*w,w);
}
