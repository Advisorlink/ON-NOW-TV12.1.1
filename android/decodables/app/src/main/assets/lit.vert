uniform mat4 uVP;
uniform mat4 uM;
attribute vec3 aPos;
attribute vec3 aNor;
varying vec3 vN;
varying vec3 vW;
void main() {
    vec4 w = uM * vec4(aPos, 1.0);
    vW = w.xyz;
    vN = mat3(uM) * aNor;
    gl_Position = uVP * w;
}
