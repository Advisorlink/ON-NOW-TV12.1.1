precision mediump float;
uniform vec3 uCol;
uniform vec3 uEye;
uniform vec4 uMat;
varying vec3 vN;
varying vec3 vW;
void main() {
    vec3 n = normalize(vN);
    vec3 v = normalize(uEye - vW);
    vec3 key = normalize(vec3(0.25, 0.9, 0.5));
    vec3 pink = normalize(vec3(-0.9, 0.25, -0.2));
    vec3 blue = normalize(vec3(0.9, 0.25, -0.2));
    float d = max(dot(n, key), 0.0);
    float wrap = dot(n, key) * 0.5 + 0.5;
    vec3 c = uCol * (0.14 + 0.36 * wrap + 0.30 * d);
    c += uCol * (vec3(1.0, 0.25, 0.6) * max(dot(n, pink), 0.0) + vec3(0.2, 0.65, 1.0) * max(dot(n, blue), 0.0)) * 0.35;
    float s = pow(max(dot(n, normalize(key + v)), 0.0), 48.0);
    float sp = pow(max(dot(n, normalize(pink + v)), 0.0), 24.0);
    float sb = pow(max(dot(n, normalize(blue + v)), 0.0), 24.0);
    float f = pow(1.0 - max(dot(n, v), 0.0), 3.0);
    vec3 r = reflect(-v, n);
    float band = smoothstep(0.25, 0.6, r.y) * (1.0 - smoothstep(0.75, 0.95, r.y));
    c += uMat.x * (vec3(1.0, 0.96, 0.88) * s + vec3(1.0, 0.2, 0.6) * sp * 0.6 + vec3(0.15, 0.7, 1.0) * sb * 0.6);
    c += uMat.y * (f * vec3(0.75, 0.8, 1.0) * 0.6 + band * 0.16);
    gl_FragColor = vec4(c * uMat.z * uMat.w, uMat.w);
}
