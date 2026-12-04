package ec.jat.camara

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Busca la última versión publicada en GitHub (Releases del repo Jat-camara),
 * la descarga y abre el instalador de Android.
 */
object Actualizador {

    private const val API = "https://api.github.com/repos/Jtbarzallo/Jat-camara/releases/latest"
    private const val ARCHIVO = "CamaraJAT-actualizacion.apk"

    /** (nombre de versión, número de versión) instalados. */
    fun versionActual(c: Context): Pair<String, Long> {
        val info = c.packageManager.getPackageInfo(c.packageName, 0)
        return Pair(info.versionName ?: "1.0", info.longVersionCode)
    }

    fun buscar(c: Context, respuesta: (String) -> Unit) {
        thread {
            val r = JSONObject()
            val (nombre, numero) = versionActual(c)
            r.put("actual", nombre)
            try {
                val con = URL(API).openConnection() as HttpURLConnection
                con.setRequestProperty("Accept", "application/vnd.github+json")
                con.setRequestProperty("User-Agent", "CamaraJAT")
                con.connectTimeout = 10000
                con.readTimeout = 15000
                val texto = con.inputStream.bufferedReader().use { it.readText() }
                val j = JSONObject(texto)
                val etiqueta = j.optString("tag_name", "")
                val nuevoNumero = etiqueta.substringAfterLast('.').toLongOrNull() ?: 0L

                var url = ""
                val archivos = j.optJSONArray("assets")
                if (archivos != null) {
                    for (i in 0 until archivos.length()) {
                        val a = archivos.getJSONObject(i)
                        if (a.optString("name").endsWith(".apk")) {
                            url = a.optString("browser_download_url")
                            break
                        }
                    }
                }
                r.put("ok", true)
                r.put("nueva", etiqueta.removePrefix("v"))
                r.put("hay", nuevoNumero > numero && url.isNotEmpty())
                r.put("url", url)
                r.put("notas", j.optString("body", ""))
                r.put("fecha", j.optString("published_at", ""))
            } catch (e: Exception) {
                r.put("ok", false)
                r.put("error", "Sin conexión con GitHub")
            }
            respuesta(r.toString())
        }
    }

    fun descargarEInstalar(c: Context, url: String, progreso: (String) -> Unit) {
        val avisar = { estado: String, pct: Int ->
            progreso(JSONObject().put("estado", estado).put("pct", pct).toString())
        }

        // Android pide permiso para instalar apps desde JAT Cámara (solo la primera vez)
        if (!c.packageManager.canRequestPackageInstalls()) {
            avisar("permiso", 0)
            val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(i)
            return
        }

        val destino = File(c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), ARCHIVO)
        if (destino.exists()) destino.delete()

        val dm = c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val pedido = DownloadManager.Request(Uri.parse(url))
            .setTitle("Actualización de JAT Cámara")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(c, Environment.DIRECTORY_DOWNLOADS, ARCHIVO)
        val id = dm.enqueue(pedido)
        avisar("descargando", 0)

        // Revisar el avance cada medio segundo
        val h = Handler(Looper.getMainLooper())
        h.post(object : Runnable {
            override fun run() {
                val cur = dm.query(DownloadManager.Query().setFilterById(id))
                if (cur == null || !cur.moveToFirst()) {
                    cur?.close()
                    avisar("error", 0)
                    return
                }
                val st = cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val hecho = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                cur.close()
                when (st) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        avisar("instalando", 100)
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            c, c.packageName + ".archivos", destino
                        )
                        val i = Intent(Intent.ACTION_VIEW)
                            .setDataAndType(uri, "application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        c.startActivity(i)
                    }
                    DownloadManager.STATUS_FAILED -> avisar("error", 0)
                    else -> {
                        val pct = if (total > 0) ((hecho * 100) / total).toInt() else 0
                        avisar("descargando", pct)
                        h.postDelayed(this, 500)
                    }
                }
            }
        })
    }
}
