package ec.jat.camara

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** Convierte fotos en caricatura: estilo dibujo (filtro) o con IA. */
object Caricatura {

    private fun lim(v: Int) = if (v < 0) 0 else if (v > 255) 255 else v

    // ------------------------------------------------------------ estilo dibujo

    /** Suaviza sin borrar bordes (filtro bilateral 5x5). */
    private fun bilateral(px: IntArray, w: Int, h: Int): IntArray {
        val r = 2
        val espacial = FloatArray(25)
        for (dy in -r..r) for (dx in -r..r) espacial[(dy + r) * 5 + dx + r] = exp(-(dx * dx + dy * dy) / 8.0).toFloat()
        val sr = 20.0
        val rango = FloatArray(195075 / 16 + 2) { exp(-(it * 16.0) / (2 * sr * sr * 3)).toFloat() }
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val c = px[y * w + x]
            val cr = (c shr 16) and 0xFF; val cg = (c shr 8) and 0xFF; val cb = c and 0xFF
            var sR = 0f; var sG = 0f; var sB = 0f; var sw = 0f
            for (dy in -r..r) {
                val yy = min(h - 1, max(0, y + dy))
                for (dx in -r..r) {
                    val xx = min(w - 1, max(0, x + dx))
                    val p = px[yy * w + xx]
                    val pr = (p shr 16) and 0xFF; val pg = (p shr 8) and 0xFF; val pb = p and 0xFF
                    val d = (pr - cr) * (pr - cr) + (pg - cg) * (pg - cg) + (pb - cb) * (pb - cb)
                    val wt = espacial[(dy + r) * 5 + dx + r] * rango[d shr 4]
                    sR += pr * wt; sG += pg * wt; sB += pb * wt; sw += wt
                }
            }
            out[y * w + x] = (0xFF shl 24) or ((sR / sw).toInt() shl 16) or ((sG / sw).toInt() shl 8) or (sB / sw).toInt()
        }
        return out
    }

    private fun promedioCaja(g: IntArray, w: Int, h: Int, r: Int): IntArray {
        val integral = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var fila = 0L
            for (x in 0 until w) {
                fila += g[y * w + x]
                integral[(y + 1) * (w + 1) + x + 1] = integral[y * (w + 1) + x + 1] + fila
            }
        }
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val x0 = max(0, x - r); val x1 = min(w, x + r + 1)
            val y0 = max(0, y - r); val y1 = min(h, y + r + 1)
            val s = integral[y1 * (w + 1) + x1] - integral[y0 * (w + 1) + x1] - integral[y1 * (w + 1) + x0] + integral[y0 * (w + 1) + x0]
            out[y * w + x] = (s / ((x1 - x0) * (y1 - y0))).toInt()
        }
        return out
    }

    /** Estilo cómic: colores planos + bordes negros. [src] con lado mayor ~1600. */
    fun dibujo(src: Bitmap): Bitmap {
        val w = src.width; val h = src.height

        // 1) Suavizar a la mitad de tamaño (más rápido) y volver a agrandar
        val chica = Bitmap.createScaledBitmap(src, max(1, w / 2), max(1, h / 2), true)
        val wc = chica.width; val hc = chica.height
        var pc = IntArray(wc * hc); chica.getPixels(pc, 0, wc, 0, 0, wc, hc); chica.recycle()
        repeat(3) { pc = bilateral(pc, wc, hc) }
        val suaveChica = Bitmap.createBitmap(wc, hc, Bitmap.Config.ARGB_8888); suaveChica.setPixels(pc, 0, wc, 0, 0, wc, hc)
        val suave = Bitmap.createScaledBitmap(suaveChica, w, h, true); suaveChica.recycle()
        val px = IntArray(w * h); suave.getPixels(px, 0, w, 0, 0, w, h); suave.recycle()

        // 2) Bordes: zonas más oscuras que su alrededor
        val orig = IntArray(w * h); src.getPixels(orig, 0, w, 0, 0, w, h)
        val g = IntArray(w * h) { val p = orig[it]; (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000 }
        val gs = promedioCaja(g, w, h, 1)
        val media = promedioCaja(gs, w, h, 4)
        val borde = BooleanArray(w * h) { gs[it] < media[it] - 8 }
        // quitar puntitos sueltos (apertura 2x2)
        val erosion = BooleanArray(w * h)
        for (y in 0 until h - 1) for (x in 0 until w - 1) {
            val i = y * w + x
            erosion[i] = borde[i] && borde[i + 1] && borde[i + w] && borde[i + w + 1]
        }
        val linea = BooleanArray(w * h)
        for (y in 0 until h - 1) for (x in 0 until w - 1) {
            val i = y * w + x
            if (erosion[i]) { linea[i] = true; linea[i + 1] = true; linea[i + w] = true; linea[i + w + 1] = true }
        }

        // 3) Colores planos (escalones de luz) + un poco más de color
        val paso = 256.0 / 9
        for (i in px.indices) {
            if (linea[i]) { px[i] = 0xFF191919.toInt(); continue }
            val p = px[i]
            val r = (p shr 16) and 0xFF; val gg = (p shr 8) and 0xFF; val b = p and 0xFF
            val l = max(1.0, (r * 299 + gg * 587 + b * 114) / 1000.0)
            val lq = (kotlin.math.floor(l / paso) + 0.6) * paso
            val k = lq / l
            var nr = r * k; var ng = gg * k; var nb = b * k
            val m = (nr + ng + nb) / 3
            nr = m + (nr - m) * 1.15; ng = m + (ng - m) * 1.15; nb = m + (nb - m) * 1.15
            px[i] = (0xFF shl 24) or (lim(nr.toInt()) shl 16) or (lim(ng.toInt()) shl 8) or lim(nb.toInt())
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    // ------------------------------------------------------------ con IA

    private const val T = 512
    private const val PASO = 448

    private fun cargarModelo(c: Context): ByteBuffer {
        val fd = c.assets.openFd("caricatura_ia.tflite")
        FileInputStream(fd.fileDescriptor).use { ent ->
            return ent.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
        }
    }

    /**
     * Caricatura con IA (modelo White-box Cartoonization, uso personal).
     * Trabaja por pedazos de 512x512 que se mezclan suave, sin costuras.
     */
    fun ia(c: Context, src: Bitmap, ladoMayor: Int = 1024, avance: (Int, Int) -> Unit): Bitmap {
        // Tamaño de trabajo: lado mayor ~1024 y ningún lado menor a 512
        var f = ladoMayor.toFloat() / max(src.width, src.height)
        if (src.width * f < T) f = T.toFloat() / src.width
        if (src.height * f < T) f = max(f, T.toFloat() / src.height)
        val img = Bitmap.createScaledBitmap(src, max(T, (src.width * f).toInt()), max(T, (src.height * f).toInt()), true)
        val w = img.width; val h = img.height
        val px = IntArray(w * h); img.getPixels(px, 0, w, 0, 0, w, h)
        if (img !== src) img.recycle()

        val suma = FloatArray(w * h * 3)
        val peso = FloatArray(w * h)
        val rampa = FloatArray(T) { min(64f, min(it + 1f, (T - it).toFloat())) / 64f }

        val ys = (0 until max(1, h - T) step PASO).toMutableList().apply { add(h - T) }.distinct().sorted()
        val xs = (0 until max(1, w - T) step PASO).toMutableList().apply { add(w - T) }.distinct().sorted()
        val total = ys.size * xs.size

        val entrada = ByteBuffer.allocateDirect(T * T * 3 * 4).order(ByteOrder.nativeOrder())
        val salida = ByteBuffer.allocateDirect(T * T * 3 * 4).order(ByteOrder.nativeOrder())
        val opciones = Interpreter.Options().setNumThreads(4)
        val modelo = Interpreter(cargarModelo(c), opciones)
        try {
            var hecho = 0
            for (y0 in ys) for (x0 in xs) {
                entrada.rewind()
                for (y in 0 until T) {
                    val fila = (y0 + y) * w + x0
                    for (x in 0 until T) {
                        val p = px[fila + x]
                        entrada.putFloat(((p shr 16) and 0xFF) / 127.5f - 1f)
                        entrada.putFloat(((p shr 8) and 0xFF) / 127.5f - 1f)
                        entrada.putFloat((p and 0xFF) / 127.5f - 1f)
                    }
                }
                entrada.rewind(); salida.rewind()
                modelo.run(entrada, salida)
                salida.rewind()
                for (y in 0 until T) for (x in 0 until T) {
                    val wt = rampa[y] * rampa[x]
                    val i = (y0 + y) * w + x0 + x
                    suma[i * 3] += salida.float * wt
                    suma[i * 3 + 1] += salida.float * wt
                    suma[i * 3 + 2] += salida.float * wt
                    peso[i] += wt
                }
                hecho++
                avance(hecho, total)
            }
        } finally {
            modelo.close()
        }

        for (i in 0 until w * h) {
            val pw = max(1e-6f, peso[i])
            var r = ((suma[i * 3] / pw + 1f) * 127.5f)
            var g = ((suma[i * 3 + 1] / pw + 1f) * 127.5f)
            var b = ((suma[i * 3 + 2] / pw + 1f) * 127.5f)
            val m = (r + g + b) / 3f
            r = m + (r - m) * 1.15f; g = m + (g - m) * 1.15f; b = m + (b - m) * 1.15f
            px[i] = (0xFF shl 24) or (lim(r.toInt()) shl 16) or (lim(g.toInt()) shl 8) or lim(b.toInt())
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }
}
