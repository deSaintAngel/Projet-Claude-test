package com.astrostack.core.registration

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * FFT complexe radix-2 en place, sur tableaux `FloatArray` separes
 * (partie reelle / imaginaire).
 *
 * Implementation maison : les tailles utilisees (patchs de 128 a 1024) sont
 * petites, et cela evite JTransforms (~500 Ko) dans l'APK.
 */
object Fft {

    fun nextPowerOfTwo(n: Int): Int {
        var v = 1
        while (v < n) v = v shl 1
        return v
    }

    fun isPowerOfTwo(n: Int) = n > 0 && (n and (n - 1)) == 0

    /** FFT 1D en place. [inverse] applique la normalisation 1/n. */
    fun transform(re: FloatArray, im: FloatArray, inverse: Boolean) {
        val n = re.size
        require(isPowerOfTwo(n)) { "La FFT radix-2 exige une taille puissance de deux" }
        // Permutation par inversion de bits.
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = (if (inverse) 2.0 else -2.0) * PI / len
            val wr = cos(ang).toFloat()
            val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var curR = 1f
                var curI = 0f
                for (k in 0 until len / 2) {
                    val uR = re[i + k]
                    val uI = im[i + k]
                    val vR = re[i + k + len / 2] * curR - im[i + k + len / 2] * curI
                    val vI = re[i + k + len / 2] * curI + im[i + k + len / 2] * curR
                    re[i + k] = uR + vR
                    im[i + k] = uI + vI
                    re[i + k + len / 2] = uR - vR
                    im[i + k + len / 2] = uI - vI
                    val nr = curR * wr - curI * wi
                    curI = curR * wi + curI * wr
                    curR = nr
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) {
            val inv = 1f / n
            for (i2 in 0 until n) { re[i2] *= inv; im[i2] *= inv }
        }
    }

    /** FFT 2D en place sur un buffer ligne-majeur de taille [w]x[h]. */
    fun transform2D(re: FloatArray, im: FloatArray, w: Int, h: Int, inverse: Boolean) {
        require(isPowerOfTwo(w) && isPowerOfTwo(h)) { "FFT 2D: dimensions puissances de deux requises" }
        val rowR = FloatArray(w)
        val rowI = FloatArray(w)
        for (y in 0 until h) {
            System.arraycopy(re, y * w, rowR, 0, w)
            System.arraycopy(im, y * w, rowI, 0, w)
            transform(rowR, rowI, inverse)
            System.arraycopy(rowR, 0, re, y * w, w)
            System.arraycopy(rowI, 0, im, y * w, w)
        }
        val colR = FloatArray(h)
        val colI = FloatArray(h)
        for (x in 0 until w) {
            for (y in 0 until h) { colR[y] = re[y * w + x]; colI[y] = im[y * w + x] }
            transform(colR, colI, inverse)
            for (y in 0 until h) { re[y * w + x] = colR[y]; im[y * w + x] = colI[y] }
        }
    }
}
