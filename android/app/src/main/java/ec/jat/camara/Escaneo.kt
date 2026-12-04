package ec.jat.camara

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.MediaStore
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Un documento escaneado guardado como PDF. */
data class DocPdf(val uri: Uri, val nombre: String, val fecha: Long)

object Escaneo {

    const val CARPETA_PDF = "Download/JATCamara/"
    val MODOS = listOf("Original", "Blanco y negro", "Alto contraste")
    val FORMATOS = listOf("PDF", "Imagen", "PDF + imagen")

    // ------------------------------------------------------------ filtros

    private fun gris(p: Int): Int {
        val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    /**
     * Calcula la "luz del papel" en cada zona (promedio de una ventana grande).
     * Así una sombra o un lado más oscuro de la hoja no ensucia el resultado.
     */
    private fun fondoPapel(g: IntArray, w: Int, h: Int): IntArray {
        val f = 8
        val ws = max(1, w / f); val hs = max(1, h / f)
        val chico = IntArray(ws * hs)
        for (y in 0 until hs) for (x in 0 until ws) {
            var s = 0; var n = 0
            for (j in 0 until f) {
                val yy = y * f + j; if (yy >= h) break
                for (i in 0 until f) { val xx = x * f + i; if (xx >= w) break; s += g[yy * w + xx]; n++ }
            }
            chico[y * ws + x] = if (n > 0) s / n else 255
        }
        // Brillo del papel: máximo local (el texto es oscuro, el papel es lo más claro)
        val r1 = max(1, min(ws, hs) / 40)
        val maxi = IntArray(ws * hs)
        for (y in 0 until hs) for (x in 0 until ws) {
            var m = 0
            for (j in max(0, y - r1)..min(hs - 1, y + r1)) for (i in max(0, x - r1)..min(ws - 1, x + r1)) {
                val v = chico[j * ws + i]; if (v > m) m = v
            }
            maxi[y * ws + x] = m
        }
        // Suavizar con un promedio
        val r2 = max(1, min(ws, hs) / 30)
        val integral = LongArray((ws + 1) * (hs + 1))
        for (y in 0 until hs) {
            var fila = 0L
            for (x in 0 until ws) {
                fila += maxi[y * ws + x]
                integral[(y + 1) * (ws + 1) + x + 1] = integral[y * (ws + 1) + x + 1] + fila
            }
        }
        val suave = IntArray(ws * hs)
        for (y in 0 until hs) for (x in 0 until ws) {
            val x0 = max(0, x - r2); val x1 = min(ws, x + r2 + 1)
            val y0 = max(0, y - r2); val y1 = min(hs, y + r2 + 1)
            val s = integral[y1 * (ws + 1) + x1] - integral[y0 * (ws + 1) + x1] - integral[y1 * (ws + 1) + x0] + integral[y0 * (ws + 1) + x0]
            suave[y * ws + x] = max(30, (s / ((x1 - x0) * (y1 - y0))).toInt())
        }
        // Volver al tamaño completo
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val ys = min(hs - 1, y / f)
            for (x in 0 until w) out[y * w + x] = suave[ys * ws + min(ws - 1, x / f)]
        }
        return out
    }

    /** modo 0 = original, 1 = blanco y negro (imprimir), 2 = alto contraste (leer). */
    fun procesar(src: Bitmap, modo: Int): Bitmap {
        if (modo == 0) return src
        val w = src.width; val h = src.height
        val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
        val g = IntArray(w * h) { gris(px[it]) }
        val fondo = fondoPapel(g, w, h)
        for (i in px.indices) {
            val rel = g[i].toDouble() / fondo[i]          // 1.0 = papel, menos = tinta
            val v = if (modo == 1) {
                if (rel < 0.80) 0 else 255
            } else {
                var n = ((rel - 0.35) / (0.92 - 0.35)).coerceIn(0.0, 1.0)
                n = n.pow(1.8)
                (n * 255).toInt()
            }
            px[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    // ------------------------------------------------------------ PDF

    /** Arma un PDF (tamaño A4) página por página, para no llenar la memoria. */
    class Pdf {
        private val doc = PdfDocument()
        private var n = 0
        private val pintura = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

        fun agregar(b: Bitmap) {
            val horizontal = b.width > b.height
            val ancho = if (horizontal) 842 else 595
            val alto = if (horizontal) 595 else 842
            val pagina = doc.startPage(PdfDocument.PageInfo.Builder(ancho, alto, ++n).create())
            val c: Canvas = pagina.canvas
            c.drawColor(Color.WHITE)
            val esc = min(ancho.toFloat() / b.width, alto.toFloat() / b.height)
            val m = Matrix().apply {
                postScale(esc, esc)
                postTranslate((ancho - b.width * esc) / 2f, (alto - b.height * esc) / 2f)
            }
            c.drawBitmap(b, m, pintura)
            doc.finishPage(pagina)
        }

        fun guardar(ctx: Context, nombre: String): Uri? {
            if (n == 0) { doc.close(); return null }
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "$nombre.pdf")
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, CARPETA_PDF)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
            if (uri == null) { doc.close(); return null }
            return try {
                ctx.contentResolver.openOutputStream(uri)?.use { doc.writeTo(it) }
                ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                uri
            } catch (e: Exception) {
                ctx.contentResolver.delete(uri, null, null); null
            } finally {
                doc.close()
            }
        }
    }

    fun listarPdf(c: Context): List<DocPdf> {
        val lista = ArrayList<DocPdf>()
        val cols = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.DATE_ADDED)
        try {
            c.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, cols,
                "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?", arrayOf("$CARPETA_PDF%"),
                "${MediaStore.Downloads.DATE_ADDED} DESC"
            )?.use { cur ->
                while (cur.moveToNext()) {
                    val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cur.getLong(0))
                    lista.add(DocPdf(uri, cur.getString(1) ?: "", cur.getLong(2)))
                }
            }
        } catch (_: Exception) {}
        return lista
    }

    /** Cantidad de páginas y miniatura de la primera página. */
    fun infoPdf(c: Context, uri: Uri, anchoMini: Int): Pair<Int, Bitmap?> {
        return try {
            c.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                PdfRenderer(fd).use { r ->
                    val total = r.pageCount
                    var mini: Bitmap? = null
                    if (total > 0) r.openPage(0).use { p ->
                        val alto = anchoMini * p.height / max(1, p.width)
                        mini = Bitmap.createBitmap(anchoMini, max(1, alto), Bitmap.Config.ARGB_8888)
                        mini!!.eraseColor(Color.WHITE)
                        p.render(mini!!, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                    Pair(total, mini)
                }
            } ?: Pair(0, null)
        } catch (_: Exception) { Pair(0, null) }
    }
}
