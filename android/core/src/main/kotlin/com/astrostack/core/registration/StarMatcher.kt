package com.astrostack.core.registration

import com.astrostack.core.stars.Star
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Appariement de deux listes d'etoiles *sans hypothese initiale*, par
 * similitude de triangles, puis estimation robuste par RANSAC.
 *
 * Principe (identique a `match` de M. Richmond, utilise par Siril) : les
 * rapports de longueurs des cotes d'un triangle sont invariants par
 * rotation, translation et homothetie. On construit donc tous les triangles
 * des N etoiles les plus brillantes de chaque image, on les indexe par ces
 * rapports, et chaque appariement de triangles fait voter trois
 * appariements d'etoiles. Les vrais appariements accumulent les votes, le
 * bruit se disperse.
 *
 * C'est ce qui permet d'aligner deux poses separees par une rotation de
 * champ de plusieurs dizaines de degres (cas d'une monture azimutale sur
 * une longue session), la ou une correlation de phase echoue completement.
 */
object StarMatcher {

    data class Options(
        /** Nombre d'etoiles les plus brillantes retenues pour la construction des triangles. */
        val maxStarsForTriangles: Int = 45,
        /** Tolerance sur les rapports de cotes. */
        val ratioTolerance: Double = 0.006,
        /** Rapport minimal petit cote / grand cote : ecarte les triangles degeneres. */
        val minSideRatio: Double = 0.12,
        val model: TransformModel = TransformModel.SIMILARITY,
        /** Distance de reprojection maximale, en pixels, pour compter un inlier. */
        val ransacThreshold: Double = 2.0,
        val ransacIterations: Int = 2000,
        val minInliers: Int = 6,
        /** Autorise une image miroir (rare : optique a nombre impair de renvois). */
        val allowMirror: Boolean = false,
        val seed: Int = 12345,
    )

    data class Result(
        val transform: Transform2D,
        val pairs: List<PointPair>,
        val inliers: Int,
        val rms: Double,
    )

    private class Triangle(
        val a: Int, val b: Int, val c: Int,   // indices d'etoiles, du plus grand au plus petit cote oppose
        val r1: Double, val r2: Double,        // rapports invariants
        val mirror: Boolean,
    )

    /**
     * @param source etoiles de l'image a recaler
     * @param reference etoiles de l'image de reference
     */
    fun match(source: List<Star>, reference: List<Star>, opt: Options = Options()): Result? {
        val n = opt.maxStarsForTriangles
        val src = source.sortedByDescending { it.flux }.take(n)
        val ref = reference.sortedByDescending { it.flux }.take(n)
        if (src.size < 3 || ref.size < 3) return null

        val ts = buildTriangles(src, opt)
        val tr = buildTriangles(ref, opt)
        if (ts.isEmpty() || tr.isEmpty()) return null

        // Indexation de la reference par r1 croissant : la recherche d'un
        // triangle candidat devient une fenetre par dichotomie.
        val sorted = tr.sortedBy { it.r1 }
        val keys = DoubleArray(sorted.size) { sorted[it].r1 }

        val votes = HashMap<Int, Int>(4096)
        for (t in ts) {
            var lo = lowerBound(keys, t.r1 - opt.ratioTolerance)
            while (lo < sorted.size && keys[lo] <= t.r1 + opt.ratioTolerance) {
                val u = sorted[lo]
                lo++
                if (abs(u.r2 - t.r2) > opt.ratioTolerance) continue
                if (!opt.allowMirror && u.mirror != t.mirror) continue
                vote(votes, t.a, u.a)
                vote(votes, t.b, u.b)
                vote(votes, t.c, u.c)
            }
        }
        if (votes.isEmpty()) return null

        // Pour chaque etoile source on ne garde que sa meilleure destination,
        // et reciproquement : appariement mutuel, tres selectif.
        val bestForSrc = HashMap<Int, Pair<Int, Int>>()
        val bestForRef = HashMap<Int, Pair<Int, Int>>()
        for ((key, count) in votes) {
            val si = key shr 16
            val ri = key and 0xFFFF
            val cs = bestForSrc[si]
            if (cs == null || count > cs.second) bestForSrc[si] = Pair(ri, count)
            val cr = bestForRef[ri]
            if (cr == null || count > cr.second) bestForRef[ri] = Pair(si, count)
        }
        val candidates = ArrayList<PointPair>()
        for ((si, v) in bestForSrc) {
            val (ri, count) = v
            if (count < 2) continue
            if (bestForRef[ri]?.first != si) continue
            val s = src[si]
            val r = ref[ri]
            candidates.add(PointPair(s.x.toDouble(), s.y.toDouble(), r.x.toDouble(), r.y.toDouble()))
        }
        if (candidates.size < opt.model.minPairs) return null

        return ransac(candidates, opt)
    }

    private fun vote(votes: HashMap<Int, Int>, s: Int, r: Int) {
        val key = (s shl 16) or r
        votes[key] = (votes[key] ?: 0) + 1
    }

    private fun buildTriangles(stars: List<Star>, opt: Options): List<Triangle> {
        val n = stars.size
        val out = ArrayList<Triangle>(n * n)
        for (i in 0 until n) for (j in i + 1 until n) for (k in j + 1 until n) {
            val d = doubleArrayOf(dist(stars[i], stars[j]), dist(stars[j], stars[k]), dist(stars[i], stars[k]))
            // Le sommet oppose au plus grand cote est designe 'a', etc.
            var iMax = 0
            var iMin = 0
            for (m in 1 until 3) {
                if (d[m] > d[iMax]) iMax = m
                if (d[m] < d[iMin]) iMin = m
            }
            if (iMax == iMin) continue
            val iMid = 3 - iMax - iMin
            val a = d[iMax]
            val b = d[iMid]
            val c = d[iMin]
            if (a < 1e-6 || c / a < opt.minSideRatio) continue
            // Sommets : opposes aux cotes. cote 0 = (i,j) -> sommet k, etc.
            val vertexOf = intArrayOf(k, i, j)
            val va = vertexOf[iMax]
            val vb = vertexOf[iMid]
            val vc = vertexOf[iMin]
            val mirror = orientation(stars[va], stars[vb], stars[vc]) < 0
            out.add(Triangle(va, vb, vc, b / a, c / a, mirror))
        }
        return out
    }

    private fun orientation(p: Star, q: Star, r: Star): Double =
        (q.x - p.x).toDouble() * (r.y - p.y) - (q.y - p.y).toDouble() * (r.x - p.x)

    private fun dist(a: Star, b: Star): Double {
        val dx = (a.x - b.x).toDouble()
        val dy = (a.y - b.y).toDouble()
        return sqrt(dx * dx + dy * dy)
    }

    private fun lowerBound(keys: DoubleArray, v: Double): Int {
        var lo = 0
        var hi = keys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (keys[mid] < v) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /**
     * RANSAC avec arret adaptatif : le nombre d'iterations necessaires est
     * reestime a chaque amelioration du meilleur consensus.
     */
    fun ransac(candidates: List<PointPair>, opt: Options): Result? {
        val minPairs = opt.model.minPairs
        if (candidates.size < minPairs) return null
        if (candidates.size == minPairs) {
            val t = ModelFit.fit(candidates, opt.model) ?: return null
            return Result(t, candidates, candidates.size, ModelFit.rmsError(candidates, t))
        }

        val rng = Random(opt.seed)
        val thr2 = opt.ransacThreshold * opt.ransacThreshold
        var best: Transform2D? = null
        var bestInliers = 0
        var iterations = opt.ransacIterations
        var it = 0
        val sample = ArrayList<PointPair>(minPairs)

        while (it < iterations && it < opt.ransacIterations) {
            it++
            sample.clear()
            val used = HashSet<Int>(minPairs * 2)
            while (sample.size < minPairs) {
                val idx = rng.nextInt(candidates.size)
                if (used.add(idx)) sample.add(candidates[idx])
            }
            val t = ModelFit.fit(sample, opt.model) ?: continue
            var inl = 0
            for (p in candidates) {
                val ex = t.applyX(p.sx, p.sy) - p.dx
                val ey = t.applyY(p.sx, p.sy) - p.dy
                if (ex * ex + ey * ey <= thr2) inl++
            }
            if (inl > bestInliers) {
                bestInliers = inl
                best = t
                val w = inl.toDouble() / candidates.size
                if (w > 0.0) {
                    val denom = 1.0 - Math.pow(w, minPairs.toDouble())
                    if (denom > 1e-9) {
                        val need = kotlin.math.ln(1e-3) / kotlin.math.ln(denom)
                        iterations = max(minPairs * 4, kotlin.math.ceil(need).toInt())
                    }
                }
            }
        }

        var model = best ?: return null
        if (bestInliers < opt.minInliers) return null

        // Reajustement final sur l'ensemble des inliers, puis une passe
        // supplementaire : le modele affine reduit le seuil et stabilise.
        var inliers = collectInliers(candidates, model, thr2)
        repeat(2) {
            val refined = ModelFit.fit(inliers, opt.model) ?: return@repeat
            model = refined
            inliers = collectInliers(candidates, model, thr2)
        }
        if (inliers.size < opt.minInliers) return null
        return Result(model, inliers, inliers.size, ModelFit.rmsError(inliers, model))
    }

    private fun collectInliers(all: List<PointPair>, t: Transform2D, thr2: Double): List<PointPair> {
        val out = ArrayList<PointPair>(all.size)
        for (p in all) {
            val ex = t.applyX(p.sx, p.sy) - p.dx
            val ey = t.applyY(p.sx, p.sy) - p.dy
            if (ex * ex + ey * ey <= thr2) out.add(p)
        }
        return out
    }

    /**
     * Appariement rapide « au plus proche voisin » quand une transformation
     * approchee est deja connue (deuxieme passe, ou poses consecutives).
     * Beaucoup moins couteux que la reconstruction des triangles.
     */
    fun matchNearest(
        source: List<Star>,
        reference: List<Star>,
        guess: Transform2D,
        searchRadius: Double = 6.0,
    ): List<PointPair> {
        val r2 = searchRadius * searchRadius
        val out = ArrayList<PointPair>(source.size)
        for (s in source) {
            val px = guess.applyX(s.x.toDouble(), s.y.toDouble())
            val py = guess.applyY(s.x.toDouble(), s.y.toDouble())
            var bestD = r2
            var best: Star? = null
            for (r in reference) {
                val dx = r.x - px
                val dy = r.y - py
                val d = dx * dx + dy * dy
                if (d < bestD) { bestD = d; best = r }
            }
            if (best != null) {
                out.add(PointPair(s.x.toDouble(), s.y.toDouble(), best.x.toDouble(), best.y.toDouble()))
            }
        }
        return out
    }
}
