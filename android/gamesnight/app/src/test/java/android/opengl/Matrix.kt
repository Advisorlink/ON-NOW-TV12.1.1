package android.opengl

import kotlin.math.*

/** Test-only stand-in so the 3D tables can be previewed off the box. */
object Matrix {
    @JvmStatic fun setIdentityM(m: FloatArray, o: Int) { for (i in 0..15) m[o + i] = if (i % 5 == 0) 1f else 0f }
    @JvmStatic fun multiplyMM(res: FloatArray, ro: Int, l: FloatArray, lo: Int, r: FloatArray, rro: Int) {
        val t = FloatArray(16); for (c in 0..3) for (rw in 0..3) { var s = 0f; for (k in 0..3) s += l[lo + k * 4 + rw] * r[rro + c * 4 + k]; t[c * 4 + rw] = s }; System.arraycopy(t, 0, res, ro, 16)
    }
    private fun post(m: FloatArray, o: Int, t: FloatArray) = multiplyMM(m, o, m.clone(), o, t, 0)
    @JvmStatic fun translateM(m: FloatArray, o: Int, x: Float, y: Float, z: Float) { val t = FloatArray(16); setIdentityM(t, 0); t[12] = x; t[13] = y; t[14] = z; post(m, o, t) }
    @JvmStatic fun scaleM(m: FloatArray, o: Int, x: Float, y: Float, z: Float) { val t = FloatArray(16); t[0] = x; t[5] = y; t[10] = z; t[15] = 1f; post(m, o, t) }
    @JvmStatic fun rotateM(m: FloatArray, o: Int, a: Float, x0: Float, y0: Float, z0: Float) {
        val n = sqrt(x0 * x0 + y0 * y0 + z0 * z0); val x = x0 / n; val y = y0 / n; val z = z0 / n; val c = cos(Math.toRadians(a.toDouble())).toFloat(); val s = sin(Math.toRadians(a.toDouble())).toFloat(); val k = 1 - c
        post(m, o, floatArrayOf(x * x * k + c, y * x * k + z * s, z * x * k - y * s, 0f, x * y * k - z * s, y * y * k + c, z * y * k + x * s, 0f, x * z * k + y * s, y * z * k - x * s, z * z * k + c, 0f, 0f, 0f, 0f, 1f))
    }
    @JvmStatic fun multiplyMV(res: FloatArray, ro: Int, m: FloatArray, mo: Int, v: FloatArray, vo: Int) { val t = FloatArray(4) { r -> (0..3).sumOf { (m[mo + it * 4 + r] * v[vo + it]).toDouble() }.toFloat() }; System.arraycopy(t, 0, res, ro, 4) }
    @JvmStatic fun perspectiveM(m: FloatArray, o: Int, fovy: Float, aspect: Float, zn: Float, zf: Float) {
        val f = 1f / tan(Math.toRadians(fovy / 2.0)).toFloat(); java.util.Arrays.fill(m, o, o + 16, 0f); m[o] = f / aspect; m[o + 5] = f; m[o + 10] = (zf + zn) / (zn - zf); m[o + 11] = -1f; m[o + 14] = 2f * zf * zn / (zn - zf)
    }
    @JvmStatic fun setLookAtM(m: FloatArray, o: Int, ex: Float, ey: Float, ez: Float, cx: Float, cy: Float, cz: Float, ux: Float, uy: Float, uz: Float) {
        var fx = cx - ex; var fy = cy - ey; var fz = cz - ez; val fl = sqrt(fx * fx + fy * fy + fz * fz); fx /= fl; fy /= fl; fz /= fl
        var sx = fy * uz - fz * uy; var sy = fz * ux - fx * uz; var sz = fx * uy - fy * ux; val sl = sqrt(sx * sx + sy * sy + sz * sz); sx /= sl; sy /= sl; sz /= sl
        val vx = sy * fz - sz * fy; val vy = sz * fx - sx * fz; val vz = sx * fy - sy * fx
        val t = floatArrayOf(sx, vx, -fx, 0f, sy, vy, -fy, 0f, sz, vz, -fz, 0f, 0f, 0f, 0f, 1f); System.arraycopy(t, 0, m, o, 16); translateM(m, o, -ex, -ey, -ez)
    }
}
