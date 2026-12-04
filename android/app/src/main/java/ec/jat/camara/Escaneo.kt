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

    /** Resultado de procesar una página: la imagen y si tenía una zona quemada por brillo. */
    class Pagina(val imagen: Bitmap, val brillo: Boolean)

    /** Promedio en caja de lado 2r+1 (con tabla acumulada). */
    private fun cajaF(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val integral = DoubleArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var fila = 0.0
            for (x in 0 until w) {
                fila += a[y * w + x]
                integral[(y + 1) * (w + 1) + x + 1] = integral[y * (w + 1) + x + 1] + fila
            }
        }
        val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val x0 = max(0, x - r); val x1 = min(w, x + r + 1)
            val y0 = max(0, y - r); val y1 = min(h, y + r + 1)
            val s = integral[y1 * (w + 1) + x1] - integral[y0 * (w + 1) + x1] - integral[y1 * (w + 1) + x0] + integral[y0 * (w + 1) + x0]
            out[y * w + x] = (s / ((x1 - x0) * (y1 - y0))).toFloat()
        }
        return out
    }

    /** Mínimo (o máximo) en una ventana de lado 2r+1, en dos pasadas. */
    private fun extremo(a: FloatArray, w: Int, h: Int, r: Int, maximo: Boolean): FloatArray {
        val tmp = FloatArray(w * h); val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var m = a[y * w + x]
            for (i in max(0, x - r)..min(w - 1, x + r)) { val v = a[y * w + i]; if (if (maximo) v > m else v < m) m = v }
            tmp[y * w + x] = m
        }
        for (y in 0 until h) for (x in 0 until w) {
            var m = tmp[y * w + x]
            for (j in max(0, y - r)..min(h - 1, y + r)) { val v = tmp[j * w + x]; if (if (maximo) v > m else v < m) m = v }
            out[y * w + x] = m
        }
        return out
    }

    /** Valor de una tabla chica (lado f veces menor) en el punto x,y, mezclando vecinos (bilineal). */
    private fun leer(s: FloatArray, ws: Int, hs: Int, f: Int, x: Int, y: Int): Float {
        val fx = (x + 0.5f) / f - 0.5f; val fy = (y + 0.5f) / f - 0.5f
        val x0 = fx.toInt().coerceIn(0, ws - 1); val y0 = fy.toInt().coerceIn(0, hs - 1)
        val x1 = min(ws - 1, x0 + 1); val y1 = min(hs - 1, y0 + 1)
        val ax = (fx - x0).coerceIn(0f, 1f); val ay = (fy - y0).coerceIn(0f, 1f)
        val a = s[y0 * ws + x0] * (1 - ax) + s[y0 * ws + x1] * ax
        val b = s[y1 * ws + x0] * (1 - ax) + s[y1 * ws + x1] * ax
        return a * (1 - ay) + b * ay
    }

    /**
     * modo 0 = original, 1 = blanco y negro (imprimir), 2 = alto contraste (leer).
     *
     * Método (dic 2026): 1) se quita la luz desigual del papel; 2) en cada zona pequeña se mide
     * lo más oscuro (tinta) y lo más claro (papel) y se decide con ESE contraste local.
     * Así las letras que el brillo dejó gris clarito vuelven a salir negras.
     * También avisa si hay una zona quemada (blanca) por brillo.
     */
    fun procesar(src: Bitmap, modo: Int): Pagina {
        val w = src.width; val h = src.height
        val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)

        // ¿Zona quemada por brillo? (bloques de 16 px casi todos blancos puros)
        val fb = 16; val wb = (w + fb - 1) / fb; val hb = (h + fb - 1) / fb
        val quemado = IntArray(wb * hb); val totalB = IntArray(wb * hb)
        for (y in 0 until h) for (x in 0 until w) {
            val i = (y / fb) * wb + x / fb
            totalB[i]++; if (gris(px[y * w + x]) >= 250) quemado[i]++
        }
        var bloquesQuemados = 0
        for (i in quemado.indices) if (quemado[i] * 10 >= totalB[i] * 8) bloquesQuemados++
        val brillo = bloquesQuemados * 100 >= quemado.size * 2   // 2 % o más de la hoja

        if (modo == 0) return Pagina(src, brillo)

        // Gris suavizado 3x3 (en dos pasadas, sin memoria extra grande)
        val gs = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val a = gris(px[y * w + max(0, x - 1)]); val b = gris(px[y * w + x]); val c = gris(px[y * w + min(w - 1, x + 1)])
            gs[y * w + x] = (a + b + c) / 3f
        }
        run {
            val col = FloatArray(h)
            for (x in 0 until w) {
                for (y in 0 until h) col[y] = gs[y * w + x]
                for (y in 0 until h) gs[y * w + x] = (col[max(0, y - 1)] + col[y] + col[min(h - 1, y + 1)]) / 3f
            }
        }

        // 1) Luz del papel por bloques de 8: máximo local + promedio
        val f8 = 8; val ws8 = (w + f8 - 1) / f8; val hs8 = (h + f8 - 1) / f8
        val chico = FloatArray(ws8 * hs8); val n8 = IntArray(ws8 * hs8)
        for (y in 0 until h) for (x in 0 until w) { val i = (y / f8) * ws8 + x / f8; chico[i] += gs[y * w + x]; n8[i]++ }
        for (i in chico.indices) chico[i] /= max(1, n8[i])
        val r1 = max(1, min(ws8, hs8) / 40); val r2 = max(1, min(ws8, hs8) / 30)
        val papel = cajaF(extremo(chico, ws8, hs8, r1, true), ws8, hs8, r2)

        // rel = 1000 en el papel, menos en la tinta
        val rel = FloatArray(w * h)
        for (y in 0 until h) {
            val fila = min(hs8 - 1, y / f8) * ws8
            for (x in 0 until w) rel[y * w + x] = min(1200f, gs[y * w + x] * 1000f / max(30f, papel[fila + min(ws8 - 1, x / f8)]))
        }

        // 2) Tinta y papel de cada zona (a 1/4 de tamaño, rápido)
        val f4 = 4; val ws4 = (w + f4 - 1) / f4; val hs4 = (h + f4 - 1) / f4
        val mn4 = FloatArray(ws4 * hs4) { 99999f }; val mx4 = FloatArray(ws4 * hs4)
        for (y in 0 until h) for (x in 0 until w) {
            val i = (y / f4) * ws4 + x / f4; val v = rel[y * w + x]
            if (v < mn4[i]) mn4[i] = v
            if (v > mx4[i]) mx4[i] = v
        }
        val r = max(2, (min(w, h) / 25) / (2 * f4))
        val mnS = cajaF(extremo(mn4, ws4, hs4, r, false), ws4, hs4, r)
        val mxS = cajaF(extremo(mx4, ws4, hs4, r, true), ws4, hs4, r)

        // 3) Decidir tinta con el contraste local ("t" se guarda encima de rel para ahorrar memoria)
        val t = rel
        val tinta = BooleanArray(w * h)
        val zona = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val mn = leer(mnS, ws4, hs4, f4, x, y); val mx = leer(mxS, ws4, hs4, f4, x, y)
            val rango = mx - mn
            val rv = rel[i]
            val tt = (rv - mn) / max(1f, rango)
            t[i] = tt
            val ok = rango > 120f && rv < mx - 70f   // hay letras en la zona y este punto es más oscuro que el papel
            zona[i] = ok
            tinta[i] = ok && tt < 0.55f
        }
        // Quitar puntitos sueltos (apertura 2x2)
        val ero = BooleanArray(w * h)
        for (y in 0 until h - 1) for (x in 0 until w - 1) {
            val i = y * w + x
            ero[i] = tinta[i] && tinta[i + 1] && tinta[i + w] && tinta[i + w + 1]
        }
        java.util.Arrays.fill(tinta, false)
        for (y in 0 until h - 1) for (x in 0 until w - 1) {
            val i = y * w + x
            if (ero[i]) { tinta[i] = true; tinta[i + 1] = true; tinta[i + w] = true; tinta[i + w + 1] = true }
        }

        if (modo == 1) {
            for (i in px.indices) px[i] = if (tinta[i]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        } else {
            // Alto contraste: grises suaves solo alrededor de las letras (bordes lisos), papel blanco
            val cerca = BooleanArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                if (!tinta[y * w + x]) continue
                for (j in max(0, y - 1)..min(h - 1, y + 1)) for (i in max(0, x - 1)..min(w - 1, x + 1)) cerca[j * w + i] = true
            }
            for (i in px.indices) {
                val v = if (zona[i] && cerca[i]) {
                    val n = ((t[i] - 0.15f) / 0.7f).coerceIn(0f, 1f).toDouble().pow(1.6)
                    (n * 255).toInt()
                } else 255
                px[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return Pagina(out, brillo)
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
