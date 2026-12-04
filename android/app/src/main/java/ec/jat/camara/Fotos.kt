package ec.jat.camara

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.camera.core.ImageCapture
import androidx.exifinterface.media.ExifInterface

data class Foto(val uri: Uri, val nombre: String, val fecha: Long)

/**
 * Las fotos se guardan en la galería del celular, en Imágenes/JATCamara.
 * Así quedan como respaldo: no se borran si se desinstala la app.
 */
object Fotos {
    const val CARPETA = "Pictures/JATCamara/"
    private val COLECCION: Uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    private fun valores(nombre: String) = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "$nombre.jpg")
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, CARPETA)
    }

    fun opcionesSalida(c: Context, nombre: String): ImageCapture.OutputFileOptions =
        ImageCapture.OutputFileOptions.Builder(c.contentResolver, COLECCION, valores(nombre)).build()

    fun guardarBitmap(c: Context, bmp: Bitmap, nombre: String, calidad: Int = 95): Uri? {
        val v = valores(nombre).apply { put(MediaStore.Images.Media.IS_PENDING, 1) }
        val uri = c.contentResolver.insert(COLECCION, v) ?: return null
        return try {
            c.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, calidad, it) }
            c.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            c.contentResolver.delete(uri, null, null)
            null
        }
    }

    /** Lista las fotos de la carpeta JATCamara. Con [prefijo] solo las de una ráfaga. */
    fun listar(c: Context, prefijo: String? = null): List<Foto> {
        val lista = ArrayList<Foto>()
        val cols = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED
        )
        val sel = StringBuilder("${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?")
        val args = arrayListOf("$CARPETA%")
        if (prefijo != null) {
            sel.append(" AND ${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?")
            args.add("$prefijo%")
        }
        val orden = if (prefijo != null) "${MediaStore.Images.Media.DISPLAY_NAME} ASC"
        else "${MediaStore.Images.Media.DATE_ADDED} DESC, ${MediaStore.Images.Media.DISPLAY_NAME} DESC"
        try {
            c.contentResolver.query(COLECCION, cols, sel.toString(), args.toTypedArray(), orden)?.use { cur ->
                val iId = cur.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val iNom = cur.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val iFec = cur.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                while (cur.moveToNext()) {
                    val uri = ContentUris.withAppendedId(COLECCION, cur.getLong(iId))
                    lista.add(Foto(uri, cur.getString(iNom) ?: "", cur.getLong(iFec)))
                }
            }
        } catch (_: Exception) {}
        return lista
    }

    /** Abre una foto como imagen, derecha (según EXIF) y con el lado mayor <= [maxLado]. */
    fun cargar(c: Context, uri: Uri, maxLado: Int): Bitmap? {
        return try {
            val op = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, op) }
            val lado = maxOf(op.outWidth, op.outHeight)
            if (lado <= 0) return null
            var muestra = 1
            while (lado / (muestra * 2) >= maxLado) muestra *= 2
            val op2 = BitmapFactory.Options().apply { inSampleSize = muestra }
            var bmp = c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, op2) } ?: return null
            val giro = c.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
            if (giro != 0) bmp = girar(bmp, giro)
            val mayor = maxOf(bmp.width, bmp.height)
            if (mayor > maxLado) {
                val f = maxLado.toFloat() / mayor
                val r = Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt(), (bmp.height * f).toInt(), true)
                if (r != bmp) bmp.recycle()
                bmp = r
            }
            bmp
        } catch (e: OutOfMemoryError) {
            null
        } catch (e: Exception) {
            null
        }
    }

    fun girar(bmp: Bitmap, grados: Int): Bitmap {
        if (grados % 360 == 0) return bmp
        val m = Matrix().apply { postRotate(grados.toFloat()) }
        val r = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        if (r != bmp) bmp.recycle()
        return r
    }

    /**
     * Borra fotos. Devuelve las que Android no dejó borrar directamente
     * (por ejemplo, fotos de antes de reinstalar la app): esas hay que confirmarlas.
     */
    fun borrar(c: Context, uris: List<Uri>): List<Uri> {
        val pendientes = ArrayList<Uri>()
        for (u in uris) {
            try {
                c.contentResolver.delete(u, null, null)
            } catch (e: SecurityException) {
                pendientes.add(u)
            } catch (_: Exception) {}
        }
        return pendientes
    }

    fun pedidoBorrar(c: Context, uris: List<Uri>): android.app.PendingIntent? =
        if (Build.VERSION.SDK_INT >= 30) MediaStore.createDeleteRequest(c.contentResolver, uris) else null
}
