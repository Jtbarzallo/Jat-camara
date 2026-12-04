package ec.jat.camara

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private fun lum(p: Int): Int {
    val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
    return (r * 299 + g * 587 + b * 114) / 1000
}

private fun lim(v: Int) = if (v < 0) 0 else if (v > 255) 255 else v

/** Qué tan nítida está una foto (más alto = menos movida). Usar con una imagen pequeña. */
object Nitidez {
    fun puntaje(bmp: Bitmap): Double {
        val w = bmp.width; val h = bmp.height
        if (w < 3 || h < 3) return 0.0
        val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h)
        val g = IntArray(w * h) { lum(px[it]) }
        var suma = 0.0; var suma2 = 0.0; var n = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val l = 4 * g[i] - g[i - 1] - g[i + 1] - g[i - w] - g[i + w]
            suma += l; suma2 += l.toDouble() * l; n++
        }
        val media = suma / n
        return suma2 / n - media * media
    }
}

/** Ajustes del editor "Mejorar". Valores de -100 a 100 (nitidez de 0 a 100). */
data class Ajuste(
    val brillo: Int = 0,
    val contraste: Int = 0,
    val color: Int = 0,
    val nitidez: Int = 0,
    val auto: Boolean = false
)

object Mejora {

    /** Tabla de "niveles automáticos": estira la luz de la foto y aclara si está oscura. */
    fun tablaAuto(px: IntArray, aclarar: Boolean): IntArray {
        val hist = IntArray(256)
        val paso = max(1, px.size / 400_000)
        var n = 0
        var i = 0
        while (i < px.size) { hist[lum(px[i])]++; n++; i += paso }
        fun percentil(p: Double): Int {
            val meta = (n * p).toLong(); var acc = 0L
            for (v in 0..255) { acc += hist[v]; if (acc >= meta) return v }
            return 255
        }
        var bajo = percentil(0.005); var alto = percentil(0.995)
        if (alto - bajo < 40) { bajo = max(0, bajo - 20); alto = min(255, alto + 20) }
        val escala = min(2.5, 255.0 / max(1, alto - bajo))
        // brillo medio después de estirar
        var suma = 0.0
        for (v in 0..255) suma += hist[v] * lim(((v - bajo) * escala).toInt())
        val media = suma / max(1, n)
        var gamma = 1.0
        if (aclarar && media < 110 && media > 1) {
            gamma = (ln(0.45) / ln(media / 255.0)).coerceIn(0.55, 1.0)
        }
        return IntArray(256) { v ->
            val e = ((v - bajo) * escala).coerceIn(0.0, 255.0) / 255.0
            lim((e.pow(gamma) * 255.0 + 0.5).toInt())
        }
    }

    fun aplicar(src: Bitmap, a: Ajuste): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)

        val auto = if (a.auto) tablaAuto(px, true) else IntArray(256) { it }
        val k = 1.0 + a.contraste / 100.0
        val b = a.brillo * 0.8
        val tabla = IntArray(256) { v -> lim(((auto[v] - 128) * k + 128 + b).toInt()) }
        val sat = 1.0 + a.color / 100.0

        for (i in px.indices) {
            val p = px[i]
            var r = tabla[(p shr 16) and 0xFF]
            var g = tabla[(p shr 8) and 0xFF]
            var bl = tabla[p and 0xFF]
            if (a.color != 0) {
                val l = (r * 299 + g * 587 + bl * 114) / 1000
                r = lim((l + (r - l) * sat).toInt()); g = lim((l + (g - l) * sat).toInt()); bl = lim((l + (bl - l) * sat).toInt())
            }
            px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
        }

        if (a.nitidez > 0) enfocar(px, w, h, a.nitidez / 100.0 * 1.6)

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    /** "Máscara de enfoque" sobre la luz: resalta bordes sin cambiar colores. */
    private fun enfocar(px: IntArray, w: Int, h: Int, cantidad: Double) {
        val l = ShortArray(w * h) { lum(px[it]).toShort() }
        val tmp = ShortArray(w * h)
        for (y in 0 until h) {
            val f = y * w
            for (x in 0 until w) {
                val x0 = if (x > 0) x - 1 else 0; val x1 = if (x < w - 1) x + 1 else w - 1
                tmp[f + x] = ((l[f + x0] + l[f + x] + l[f + x1]) / 3).toShort()
            }
        }
        for (y in 0 until h) {
            val y0 = if (y > 0) y - 1 else 0; val y1 = if (y < h - 1) y + 1 else h - 1
            for (x in 0 until w) {
                val i = y * w + x
                val borroso = (tmp[y0 * w + x] + tmp[i] + tmp[y1 * w + x]) / 3
                val d = ((l[i] - borroso) * cantidad).toInt()
                if (d == 0) continue
                val p = px[i]
                val r = lim(((p shr 16) and 0xFF) + d)
                val g = lim(((p shr 8) and 0xFF) + d)
                val bl = lim((p and 0xFF) + d)
                px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
        }
    }
}

/**
 * Modo nocturno: junta varias fotos iguales en una. Alinea cada foto con la primera
 * (por si la mano se movió un poco) y promedia: baja el ruido (los "granitos")
 * y permite aclarar la foto sin que se vea sucia.
 */
class Apilador {
    private var w = 0; private var h = 0
    private lateinit var suma: IntArray
    private lateinit var cuenta: ByteArray
    private lateinit var refChica: IntArray; private var wc = 0; private var hc = 0
    private lateinit var refMedia: IntArray; private var wm = 0; private var hm = 0
    var fotos = 0; private set

    private fun reducir(px: IntArray, f: Int): Triple<IntArray, Int, Int> {
        val ww = w / f; val hh = h / f
        val out = IntArray(ww * hh)
        for (y in 0 until hh) for (x in 0 until ww) {
            var s = 0
            for (j in 0 until f) { val fila = (y * f + j) * w + x * f; for (i in 0 until f) s += lum(px[fila + i]) }
            out[y * ww + x] = s / (f * f)
        }
        return Triple(out, ww, hh)
    }

    private fun diferencia(ref: IntArray, frm: IntArray, ww: Int, hh: Int, dx: Int, dy: Int, paso: Int): Long {
        val mx = ww / 10 + abs(dx); val my = hh / 10 + abs(dy)
        var s = 0L; var n = 0
        var y = my
        while (y < hh - my) {
            var x = mx
            val fr = y * ww; val ff = (y + dy) * ww + dx
            while (x < ww - mx) { s += abs(ref[fr + x] - frm[ff + x]); n++; x += paso }
            y += paso
        }
        return if (n == 0) Long.MAX_VALUE else s * 1000 / n
    }

    fun agregar(bmp: Bitmap) {
        if (fotos == 0) {
            w = bmp.width; h = bmp.height
            suma = IntArray(w * h * 3); cuenta = ByteArray(w * h)
        } else if (bmp.width != w || bmp.height != h) return

        val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h)
        var dx = 0; var dy = 0
        if (fotos == 0) {
            reducir(px, 8).let { refChica = it.first; wc = it.second; hc = it.third }
            reducir(px, 2).let { refMedia = it.first; wm = it.second; hm = it.third }
        } else {
            // 1) búsqueda gruesa (imagen 8 veces más chica)
            val chica = reducir(px, 8).first
            var mejor = Long.MAX_VALUE; var bx = 0; var by = 0
            for (j in -12..12) for (i in -12..12) {
                val d = diferencia(refChica, chica, wc, hc, i, j, 1)
                if (d < mejor) { mejor = d; bx = i; by = j }
            }
            // 2) ajuste fino (imagen 2 veces más chica)
            val media = reducir(px, 2).first
            mejor = Long.MAX_VALUE; var fx = bx * 4; var fy = by * 4
            val cx = bx * 4; val cy = by * 4
            for (j in -4..4) for (i in -4..4) {
                val d = diferencia(refMedia, media, wm, hm, cx + i, cy + j, 3)
                if (d < mejor) { mejor = d; fx = cx + i; fy = cy + j }
            }
            dx = fx * 2; dy = fy * 2
        }
        for (y in 0 until h) {
            val sy = y + dy
            if (sy < 0 || sy >= h) continue
            for (x in 0 until w) {
                val sx = x + dx
                if (sx < 0 || sx >= w) continue
                val p = px[sy * w + sx]; val i = y * w + x
                suma[i * 3] += (p shr 16) and 0xFF
                suma[i * 3 + 1] += (p shr 8) and 0xFF
                suma[i * 3 + 2] += p and 0xFF
                cuenta[i]++
            }
        }
        fotos++
    }

    fun resultado(): Bitmap? {
        if (fotos == 0) return null
        val px = IntArray(w * h)
        for (i in px.indices) {
            val c = max(1, cuenta[i].toInt())
            px[i] = (0xFF shl 24) or ((suma[i * 3] / c) shl 16) or ((suma[i * 3 + 1] / c) shl 8) or (suma[i * 3 + 2] / c)
        }
        val tabla = Mejora.tablaAuto(px, true)
        for (i in px.indices) {
            val p = px[i]
            px[i] = (0xFF shl 24) or (tabla[(p shr 16) and 0xFF] shl 16) or (tabla[(p shr 8) and 0xFF] shl 8) or tabla[p and 0xFF]
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }
}
