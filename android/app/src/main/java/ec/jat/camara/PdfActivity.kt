package ec.jat.camara

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.max

/** Ver un PDF escaneado dentro de la app (sin otro programa). */
class PdfActivity : Pantalla() {

    private var uri: Uri? = null
    private lateinit var paginas: LinearLayout
    private lateinit var titulo: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uri = intent.data

        paginas = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(10), dp(10), dp(10)) }
        val cuerpo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(ScrollView(context).apply { setBackgroundColor(TARJETA); addView(paginas) }, LinearLayout.LayoutParams(-1, 0, 1f))
            val botones = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(10), dp(12), dp(14)) }
            botones.addView(boton("📤 Enviar", true) { enviar() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) })
            botones.addView(boton("🗑 Borrar") { borrar() }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(botones)
        }
        titulo = armar("Documento PDF", cuerpo)
        cargar()
    }

    private fun cargar() {
        val u = uri ?: return
        val ancho = resources.displayMetrics.widthPixels - dp(20)
        Thread {
            var fd: ParcelFileDescriptor? = null
            try {
                val abierto = contentResolver.openFileDescriptor(u, "r") ?: return@Thread
                fd = abierto
                PdfRenderer(abierto).use { r ->
                    val total = r.pageCount
                    runOnUiThread { titulo.text = "Documento · $total pág." }
                    for (i in 0 until total) {
                        val b = r.openPage(i).use { p ->
                            val alto = ancho * p.height / max(1, p.width)
                            Bitmap.createBitmap(ancho, max(1, alto), Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(Color.WHITE)
                                p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                        runOnUiThread {
                            paginas.addView(ImageView(this).apply {
                                setImageBitmap(b); adjustViewBounds = true
                                elevation = dp(2).toFloat()
                            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
                            paginas.addView(texto("Página ${i + 1} de $total", 15f, GRIS).apply {
                                textAlignment = View.TEXT_ALIGNMENT_CENTER; setPadding(0, 0, 0, dp(14))
                            })
                        }
                    }
                }
            } catch (_: OutOfMemoryError) {
            } catch (_: Exception) {
                runOnUiThread { Toast.makeText(this, "No se pudo abrir el PDF", Toast.LENGTH_LONG).show() }
            } finally {
                try { fd?.close() } catch (_: Exception) {}
            }
        }.start()
    }

    private fun enviar() {
        val u = uri ?: return
        val i = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, u)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, "Enviar PDF"))
    }

    private fun borrar() {
        val u = uri ?: return
        AlertDialog.Builder(this).setTitle("¿Borrar este PDF?").setMessage("No se puede recuperar.")
            .setPositiveButton("Sí, borrar") { _, _ ->
                try { contentResolver.delete(u, null, null); finish() } catch (_: Exception) {
                    Toast.makeText(this, "Android no dejó borrarlo. Bórralo desde Archivos.", Toast.LENGTH_LONG).show()
                }
            }.setNegativeButton("No", null).show()
    }
}
