package ec.jat.camara

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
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
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import java.util.concurrent.Executors

/** Revisar una ráfaga: ⭐ la más nítida, quedarse con la mejor o borrar las marcadas. */
class RafagaActivity : Pantalla() {

    private var prefijo = ""
    private var fotos: List<Foto> = emptyList()
    private val marcadas = HashSet<Uri>()
    private val puntajes = HashMap<Uri, Double>()
    private val enCola = HashSet<Uri>()
    private var mejor: Uri? = null

    private lateinit var titulo: TextView
    private lateinit var info: TextView
    private lateinit var adaptador: Adaptador

    private val cache = object : LruCache<Uri, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Uri, value: Bitmap) = value.byteCount
    }
    private val hilos = Executors.newFixedThreadPool(3)
    private val hiloNitidez = Executors.newSingleThreadExecutor()

    private val confirmarBorrado = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        marcadas.clear(); recargar()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefijo = intent.getStringExtra("rafaga") ?: ""

        info = texto("", 17f, GRIS).apply { setPadding(dp(16), dp(10), dp(16), dp(8)) }
        val grilla = GridView(this).apply {
            numColumns = 2
            horizontalSpacing = dp(8); verticalSpacing = dp(8)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            setPadding(dp(10), 0, dp(10), 0)
            clipToPadding = false
        }
        adaptador = Adaptador()
        grilla.adapter = adaptador
        grilla.setOnItemClickListener { _, _, pos, _ ->
            startActivity(Intent(this, VisorActivity::class.java)
                .putExtra("prefijo", prefijo).putExtra("uri", fotos[pos].uri.toString()))
        }

        val abajo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(14)) }
        abajo.addView(boton("⭐ Quedarme solo con la mejor", true) { quedarseConMejor() }, LinearLayout.LayoutParams(-1, -2))
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        fila.addView(boton("🗑 Borrar marcadas") { borrarMarcadas() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) })
        fila.addView(boton("✓ Guardar todas") { finish() }, LinearLayout.LayoutParams(0, -2, 1f))
        abajo.addView(fila)

        val cuerpo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(info)
            addView(grilla, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(abajo)
        }
        titulo = armar("Ráfaga", cuerpo)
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
                if (fotos.isEmpty()) { finish(); return@runOnUiThread }
                marcadas.retainAll(lista.map { it.uri }.toSet())
                adaptador.notifyDataSetChanged()
                actualizarTextos()
                analizarNitidez()
            }
        }.start()
    }

    private fun actualizarTextos() {
        titulo.text = "Ráfaga · ${fotos.size} fotos"
        val listas = fotos.count { puntajes.containsKey(it.uri) }
        info.text = if (listas < fotos.size) "Buscando la foto más nítida… $listas / ${fotos.size}"
        else "⭐ = la más nítida (menos movida). Toca ☐ para marcar las que quieras borrar."
    }

    private fun analizarNitidez() {
        for (f in fotos.filter { !puntajes.containsKey(it.uri) && enCola.add(it.uri) }) {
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
        if (m == null || fotos.any { !puntajes.containsKey(it.uri) }) {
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
                if (pedido != null) confirmarBorrado.launch(IntentSenderRequest.Builder(pedido.intentSender).build())
                else { marcadas.clear(); recargar() }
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
            estrella.visibility = if (f.uri == mejor) View.VISIBLE else View.GONE
            val sel = marcadas.contains(f.uri)
            marca.text = if (sel) "☑" else "☐"
            marca.background = fondoRedondo(if (sel) AZUL else 0xCCFFFFFF.toInt(), dp(10).toFloat())
            marca.setTextColor(if (sel) Color.WHITE else TEXTO)
            marca.setOnClickListener {
                if (!marcadas.add(f.uri)) marcadas.remove(f.uri)
                notifyDataSetChanged()
            }
            return celda
        }

        private fun crearCelda(): FrameLayout = FrameLayout(this@RafagaActivity).apply {
            layoutParams = AbsListView.LayoutParams(-1, dp(190))
            background = fondoRedondo(SEL, dp(14).toFloat())
            clipToOutline = true
            addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }, FrameLayout.LayoutParams(-1, -1))
            addView(texto("⭐ MEJOR", 16f, Color.WHITE, true).apply {
                background = fondoRedondo(AZUL, dp(12).toFloat())
                setPadding(dp(10), dp(5), dp(10), dp(5))
            }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(8), 0, 0, dp(8)) })
            addView(texto("☐", 28f, TEXTO, true).apply { gravity = Gravity.CENTER },
                FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) })
        }
    }
}
