package ec.jat.camara

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Pestaña "Escanear": usa el escáner de Google (detecta bordes y endereza la hoja)
 * y luego aplica nuestro modo (blanco y negro / alto contraste) y arma el PDF.
 */
class EscanerActivity : Pantalla() {

    override val pestana = 1

    private lateinit var lista: LinearLayout
    private lateinit var estado: TextView
    private val chipsModo = ArrayList<TextView>()
    private val chipsFormato = ArrayList<TextView>()
    private val hilo = Executors.newSingleThreadExecutor()
    private val miniaturas = Executors.newFixedThreadPool(2)
    private val cache = LruCache<Uri, Pair<Int, Bitmap?>>(40)
    private var trabajando = false

    private val lanzador = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val res = GmsDocumentScanningResult.fromActivityResultIntent(r.data)
        val paginas = res?.pages?.map { it.imageUri } ?: emptyList()
        if (r.resultCode == RESULT_OK && paginas.isNotEmpty()) guardar(paginas)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val caja = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, dp(20)) }

        // Botón grande para escanear
        val grande = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = fondoRedondo(AZUL, dp(18).toFloat())
            setPadding(dp(20), dp(20), dp(20), dp(20))
            addView(icono(R.drawable.ic_documento, android.graphics.Color.WHITE, 40))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, 0, 0)
                addView(texto("Escanear documento", 22f, android.graphics.Color.WHITE, true))
                addView(texto("Recibos, hojas, etiquetas, notas", 16f, AZUL_CLARO))
            })
            setOnClickListener { escanear() }
        }
        caja.addView(grande, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(14), dp(6), dp(14), dp(6)) })

        estado = texto("", 17f, AZUL, true).apply { setPadding(dp(18), dp(6), dp(18), 0); visibility = View.GONE }
        caja.addView(estado)

        caja.addView(subtitulo("Cómo guardarlo"))
        for ((i, m) in Escaneo.MODOS.withIndex()) chipsModo.add(chip(m) { Ajustes.setModoEscaneo(this, i); pintar() })
        caja.addView(filaChips(chipsModo))
        caja.addView(texto("Blanco y negro: para imprimir.  Alto contraste: letras oscuras sobre fondo claro, para leer mejor.", 15f, GRIS)
            .apply { setPadding(dp(18), dp(2), dp(18), 0) })

        caja.addView(subtitulo("Formato"))
        for ((i, f) in Escaneo.FORMATOS.withIndex()) chipsFormato.add(chip(f) { Ajustes.setFormatoEscaneo(this, i); pintar() })
        caja.addView(filaChips(chipsFormato))

        caja.addView(subtitulo("Mis escaneos"))
        lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        caja.addView(lista)

        armar("Escanear", ScrollView(this).apply { addView(caja) })
        pintar()

        if (intent?.action == "ec.jat.camara.ESCANEAR" && savedInstanceState == null) escanear()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == "ec.jat.camara.ESCANEAR") escanear()
    }

    override fun onResume() {
        super.onResume()
        recargar()
    }

    override fun onDestroy() {
        super.onDestroy()
        hilo.shutdown(); miniaturas.shutdownNow()
    }

    private fun subtitulo(t: String) = texto(t, 20f, TEXTO, true).apply { setPadding(dp(18), dp(20), dp(18), dp(4)) }

    private fun pintar() {
        val m = Ajustes.modoEscaneo(this); val f = Ajustes.formatoEscaneo(this)
        chipsModo.forEachIndexed { i, c -> pintarChip(c, i == m) }
        chipsFormato.forEachIndexed { i, c -> pintarChip(c, i == f) }
    }

    private fun escanear() {
        if (trabajando) return
        val opciones = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(30)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(opciones).getStartScanIntent(this)
            .addOnSuccessListener { lanzador.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener {
                AlertDialog.Builder(this).setTitle("No se pudo abrir el escáner")
                    .setMessage("El escáner es de Google y la primera vez se descarga. Revisa que tengas internet y que Servicios de Google Play esté actualizado, y vuelve a intentar.")
                    .setPositiveButton("Entendido", null).show()
            }
    }

    private fun guardar(paginas: List<Uri>) {
        trabajando = true
        val modo = Ajustes.modoEscaneo(this); val formato = Ajustes.formatoEscaneo(this)
        estado.visibility = View.VISIBLE
        estado.text = "Preparando 0 / ${paginas.size}…"
        hilo.execute {
            val hora = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val pdf = if (formato != 1) Escaneo.Pdf() else null
            var imagenes = 0
            var fallas = 0
            val conBrillo = ArrayList<Int>()
            for ((i, u) in paginas.withIndex()) {
                // Primero a alta resolución (3200 px); si no alcanza la memoria, a 2400
                var hecha: Escaneo.Pagina? = null
                for (lado in intArrayOf(3200, 2400)) {
                    try {
                        val original = Fotos.cargar(this, u, lado) ?: break
                        val pg = Escaneo.procesar(original, modo)
                        if (pg.imagen !== original) original.recycle()
                        hecha = pg; break
                    } catch (_: OutOfMemoryError) { System.gc() } catch (_: Exception) { break }
                }
                if (hecha == null) { fallas++; continue }
                if (hecha.brillo) conBrillo.add(i + 1)
                try {
                    if (formato != 0) {
                        val nombre = if (paginas.size > 1) String.format(Locale.US, "JAT_ESCANEO_%s_p%02d", hora, i + 1) else "JAT_ESCANEO_$hora"
                        if (Fotos.guardarBitmap(this, hecha.imagen, nombre, 95, Fotos.CARPETA_ESCANEOS) != null) imagenes++
                    }
                    pdf?.agregar(hecha.imagen)
                } catch (_: OutOfMemoryError) { fallas++ } catch (_: Exception) { fallas++ }
                hecha.imagen.recycle()
                runOnUiThread { estado.text = "Preparando ${i + 1} / ${paginas.size}…" }
            }
            val pdfUri = pdf?.guardar(this, "JAT_ESCANEO_$hora")
            runOnUiThread {
                trabajando = false
                val partes = ArrayList<String>()
                if (pdfUri != null) partes.add("PDF de ${paginas.size - fallas} página(s)")
                if (imagenes > 0) partes.add("$imagenes imagen(es)")
                estado.text = if (partes.isEmpty()) "No se pudo guardar el escaneo" else "Guardado ✓ " + partes.joinToString(" y ")
                recargar()
                if (conBrillo.isNotEmpty()) avisarBrillo(conBrillo, pdfUri)
                else if (pdfUri != null) startActivity(Intent(this, PdfActivity::class.java).setData(pdfUri))
            }
        }
    }

    /** Aviso cuando una página tiene una zona quemada por el brillo (ahí no se pueden recuperar letras). */
    private fun avisarBrillo(paginas: List<Int>, pdfUri: Uri?) {
        val cuales = if (paginas.size == 1) "la página ${paginas[0]}" else "las páginas " + paginas.joinToString(", ")
        val d = AlertDialog.Builder(this)
            .setTitle("⚠️ Hay brillo en $cuales")
            .setMessage("Una parte de la hoja salió blanca por un reflejo y ahí se pueden perder letras.\n\n" +
                "Para que salga mejor:\n" +
                "• Apaga el flash.\n" +
                "• Pon la luz a un costado de la hoja, no encima.\n" +
                "• Si ves el reflejo de la lámpara en la pantalla, inclina un poco el celular o mueve la hoja.")
            .setPositiveButton("Escanear otra vez") { _, _ -> escanear() }
        if (pdfUri != null) d.setNegativeButton("Ver como quedó") { _, _ -> startActivity(Intent(this, PdfActivity::class.java).setData(pdfUri)) }
        else d.setNegativeButton("Está bien", null)
        d.show()
    }

    // ------------------------------------------------------------ lista

    private fun recargar() {
        Thread {
            val pdfs = Escaneo.listarPdf(this)
            val imgs = Fotos.listar(this, carpeta = Fotos.CARPETA_ESCANEOS)
            runOnUiThread { mostrar(pdfs, imgs) }
        }.start()
    }

    private fun fecha(seg: Long) = SimpleDateFormat("d MMM yyyy · HH:mm", Locale("es")).format(Date(seg * 1000))

    private fun mostrar(pdfs: List<DocPdf>, imgs: List<Foto>) {
        lista.removeAllViews()
        if (pdfs.isEmpty() && imgs.isEmpty()) {
            lista.addView(texto("Todavía no hay escaneos.\nToca \"Escanear documento\" para empezar.", 17f, GRIS).apply {
                gravity = Gravity.CENTER; setPadding(dp(20), dp(30), dp(20), dp(30))
            })
            return
        }
        for (d in pdfs) {
            val fila = FilaLista(this)
            fila.titulo.text = "Documento PDF"
            fila.linea1.text = fecha(d.fecha)
            fila.linea2.text = "PDF"
            val enCache = cache.get(d.uri)
            if (enCache != null) ponerInfo(fila, enCache) else miniaturas.execute {
                val info = Escaneo.infoPdf(this, d.uri, 200)
                cache.put(d.uri, info)
                runOnUiThread { ponerInfo(fila, info) }
            }
            fila.setOnClickListener { startActivity(Intent(this, PdfActivity::class.java).setData(d.uri)) }
            fila.menu.setOnClickListener { menu(fila.menu, d.uri, "application/pdf") }
            lista.addView(fila)
        }
        for (f in imgs) {
            val fila = FilaLista(this)
            fila.titulo.text = "Documento (imagen)"
            fila.linea1.text = fecha(f.fecha)
            fila.linea2.text = "Imagen JPG"
            miniaturas.execute {
                val b = try { contentResolver.loadThumbnail(f.uri, Size(200, 200), null) } catch (_: Exception) { null }
                runOnUiThread { fila.miniatura.setImageBitmap(b) }
            }
            fila.setOnClickListener {
                startActivity(Intent(this, VisorActivity::class.java)
                    .putExtra("carpeta", Fotos.CARPETA_ESCANEOS).putExtra("uri", f.uri.toString()))
            }
            fila.menu.setOnClickListener { menu(fila.menu, f.uri, "image/jpeg") }
            lista.addView(fila)
        }
    }

    private fun ponerInfo(fila: FilaLista, info: Pair<Int, Bitmap?>) {
        fila.miniatura.setImageBitmap(info.second)
        fila.miniatura.setBackgroundColor(android.graphics.Color.WHITE)
        if (info.first > 0) fila.linea2.text = "PDF · ${info.first} página" + if (info.first == 1) "" else "s"
    }

    private fun menu(ancla: View, uri: Uri, tipo: String) {
        val p = PopupMenu(this, ancla)
        p.menu.add(0, 1, 0, "Enviar")
        p.menu.add(0, 2, 1, "Borrar")
        p.setOnMenuItemClickListener {
            if (it.itemId == 1) {
                val i = Intent(Intent.ACTION_SEND).setType(tipo).putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(Intent.createChooser(i, "Enviar"))
            } else {
                AlertDialog.Builder(this).setTitle("¿Borrar este escaneo?").setMessage("No se puede recuperar.")
                    .setPositiveButton("Sí, borrar") { _, _ ->
                        try { contentResolver.delete(uri, null, null) } catch (_: Exception) {
                            Toast.makeText(this, "Android no dejó borrarlo. Bórralo desde Archivos.", Toast.LENGTH_LONG).show()
                        }
                        recargar()
                    }.setNegativeButton("No", null).show()
            }
            true
        }
        p.show()
    }
}
