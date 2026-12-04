package ec.jat.camara

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * Galería de Cámara JAT. Con el extra "rafaga" muestra solo esa ráfaga,
 * marca con ⭐ la foto más nítida y deja borrar las demás.
 */
class GaleriaActivity : ComponentActivity() {

    private var prefijo: String? = null
    private var fotos: List<Foto> = emptyList()
    private val marcadas = HashSet<Uri>()
    private val puntajes = HashMap<Uri, Double>()
    private val enCola = HashSet<Uri>()
    private var mejor: Uri? = null

    private lateinit var titulo: TextView
    private lateinit var info: TextView
    private lateinit var grilla: GridView
    private lateinit var adaptador: Adaptador
    private lateinit var barraRafaga: LinearLayout

    private val cache = object : LruCache<Uri, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(k: Uri, v: Bitmap) = v.byteCount
    }
    private val hilos = Executors.newFixedThreadPool(3)
    private val hiloNitidez = Executors.newSingleThreadExecutor()

    private val pedirPermiso = registerForActivityResult(ActivityResultContracts.RequestPermission()) { recargar() }
    private val confirmarBorrado = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        marcadas.clear(); recargar()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = FONDO
        window.navigationBarColor = FONDO
        prefijo = intent.getStringExtra("rafaga")

        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(FONDO)
            setPadding(dp(10), dp(34), dp(10), dp(10))
        }
        val arriba = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        arriba.addView(boton("◀ Volver") { finish() })
        titulo = texto("", 24f, TEXTO, true).apply { setPadding(dp(12), 0, 0, 0) }
        arriba.addView(titulo)
        raiz.addView(arriba)

        info = texto("", 16f, GRIS).apply { setPadding(dp(4), dp(8), dp(4), dp(8)) }
        raiz.addView(info)

        grilla = GridView(this).apply {
            numColumns = if (prefijo != null) 2 else 3
            horizontalSpacing = dp(6); verticalSpacing = dp(6)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
        }
        adaptador = Adaptador()
        grilla.adapter = adaptador
        grilla.setOnItemClickListener { _, _, pos, _ ->
            startActivity(Intent(this, VisorActivity::class.java)
                .putExtra("prefijo", prefijo).putExtra("indice", pos))
        }
        raiz.addView(grilla, LinearLayout.LayoutParams(-1, 0, 1f))

        barraRafaga = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
        barraRafaga.addView(boton("⭐ Quedarme solo con la mejor", VERDE, Color.BLACK) { quedarseConMejor() },
            LinearLayout.LayoutParams(-1, -2))
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        fila.addView(boton("🗑 Borrar marcadas") { borrarMarcadas() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        fila.addView(boton("✓ Guardar todas") { finish() }, LinearLayout.LayoutParams(0, -2, 1f))
        barraRafaga.addView(fila)
        barraRafaga.visibility = if (prefijo != null) View.VISIBLE else View.GONE
        raiz.addView(barraRafaga)

        setContentView(raiz)

        // Para ver también fotos de antes de reinstalar la app
        val permiso = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        if (prefijo == null && ContextCompat.checkSelfPermission(this, permiso) != PackageManager.PERMISSION_GRANTED) {
            pedirPermiso.launch(permiso)
        }
    }

    override fun onResume() {
        super.onResume()
        recargar()
    }

    override fun onDestroy() {
        super.onDestroy()
        hilos.shutdownNow(); hiloNitidez.shutdownNow()
    }

    private fun recargar() {
        Thread {
            val lista = Fotos.listar(this, prefijo)
            runOnUiThread {
                fotos = lista
                marcadas.retainAll(lista.map { it.uri }.toSet())
                adaptador.notifyDataSetChanged()
                actualizarTextos()
                if (prefijo != null) analizarNitidez()
            }
        }.start()
    }

    private fun actualizarTextos() {
        if (prefijo == null) {
            titulo.text = "Mis fotos"
            info.text = if (fotos.isEmpty()) "Todavía no hay fotos." else "${fotos.size} fotos · carpeta Imágenes/JATCamara"
        } else {
            titulo.text = "Ráfaga · ${fotos.size} fotos"
            val faltan = fotos.count { !puntajes.containsKey(it.uri) }
            info.text = if (faltan > 0) "Buscando la foto más nítida… ${fotos.size - faltan} / ${fotos.size}"
            else "⭐ = la más nítida (menos movida). Toca ☐ para marcar las que quieras borrar."
        }
    }

    private fun analizarNitidez() {
        val pendientes = fotos.filter { !puntajes.containsKey(it.uri) && enCola.add(it.uri) }
        for (f in pendientes) {
            hiloNitidez.execute {
                val bmp = Fotos.cargar(this, f.uri, 640)
                val p = if (bmp != null) Nitidez.puntaje(bmp).also { bmp.recycle() } else 0.0
                runOnUiThread {
                    puntajes[f.uri] = p
                    mejor = fotos.filter { puntajes.containsKey(it.uri) }.maxByOrNull { puntajes[it.uri] ?: 0.0 }?.uri
                    actualizarTextos()
                    adaptador.notifyDataSetChanged()
                }
            }
        }
    }

    private fun quedarseConMejor() {
        val m = mejor
        if (m == null || puntajes.size < fotos.size) {
            Toast.makeText(this, "Espera, todavía estoy revisando las fotos…", Toast.LENGTH_SHORT).show(); return
        }
        val otras = fotos.map { it.uri }.filter { it != m }
        if (otras.isEmpty()) { finish(); return }
        AlertDialog.Builder(this)
            .setTitle("¿Quedarte solo con la ⭐?")
            .setMessage("Se borrarán ${otras.size} fotos de esta ráfaga y queda solo la más nítida.")
            .setPositiveButton("Sí, borrar") { _, _ -> borrar(otras) }
            .setNegativeButton("No", null).show()
    }

    private fun borrarMarcadas() {
        if (marcadas.isEmpty()) {
            Toast.makeText(this, "Toca ☐ en las fotos que quieras borrar", Toast.LENGTH_SHORT).show(); return
        }
        val lista = marcadas.toList()
        AlertDialog.Builder(this)
            .setTitle("¿Borrar ${lista.size} fotos?")
            .setMessage("No se pueden recuperar.")
            .setPositiveButton("Sí, borrar") { _, _ -> borrar(lista) }
            .setNegativeButton("No", null).show()
    }

    private fun borrar(lista: List<Uri>) {
        Thread {
            val pendientes = Fotos.borrar(this, lista)
            runOnUiThread {
                val pedido = if (pendientes.isNotEmpty()) Fotos.pedidoBorrar(this, pendientes) else null
                if (pedido != null) {
                    confirmarBorrado.launch(IntentSenderRequest.Builder(pedido.intentSender).build())
                } else {
                    marcadas.clear(); recargar()
                }
            }
        }.start()
    }

    private inner class Adaptador : BaseAdapter() {
        override fun getCount() = fotos.size
        override fun getItem(p: Int) = fotos[p]
        override fun getItemId(p: Int) = p.toLong()

        override fun getView(pos: Int, reciclada: View?, padre: ViewGroup): View {
            val celda = (reciclada as? FrameLayout) ?: crearCelda()
            val img = celda.getChildAt(0) as ImageView
            val estrella = celda.getChildAt(1) as TextView
            val marca = celda.getChildAt(2) as TextView
            val f = fotos[pos]

            img.tag = f.uri
            val enCache = cache.get(f.uri)
            if (enCache != null) img.setImageBitmap(enCache)
            else {
                img.setImageBitmap(null)
                hilos.execute {
                    val bmp = try { contentResolver.loadThumbnail(f.uri, Size(360, 360), null) } catch (_: Exception) { null }
                    if (bmp != null) {
                        cache.put(f.uri, bmp)
                        runOnUiThread { if (img.tag == f.uri) img.setImageBitmap(bmp) }
                    }
                }
            }

            estrella.visibility = if (prefijo != null && f.uri == mejor) View.VISIBLE else View.GONE
            if (prefijo != null) {
                marca.visibility = View.VISIBLE
                marca.text = if (marcadas.contains(f.uri)) "☑" else "☐"
                marca.setOnClickListener {
                    if (!marcadas.add(f.uri)) marcadas.remove(f.uri)
                    marca.text = if (marcadas.contains(f.uri)) "☑" else "☐"
                }
            } else marca.visibility = View.GONE
            return celda
        }

        private fun crearCelda(): FrameLayout {
            val lado = if (prefijo != null) dp(170) else dp(115)
            return FrameLayout(this@GaleriaActivity).apply {
                layoutParams = AbsListView.LayoutParams(-1, lado)
                setBackgroundColor(PANEL)
                addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }, FrameLayout.LayoutParams(-1, -1))
                addView(texto("⭐ MEJOR", 16f, Color.BLACK, true).apply {
                    background = fondoRedondo(0xFFFFD60A.toInt(), dp(10).toFloat())
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(6), 0, 0, dp(6)) })
                addView(texto("☐", 30f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER
                    background = fondoRedondo(0x99000000.toInt(), dp(10).toFloat())
                }, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(4), dp(4), 0) })
            }
        }
    }
}
