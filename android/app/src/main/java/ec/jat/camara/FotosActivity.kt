package ec.jat.camara

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.TextView
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Una fila de la lista: una foto o una ráfaga completa. */
data class Entrada(val tipo: Int, val foto: Foto, val fotos: List<Foto>, val prefijo: String?)

/** Pestaña "Fotos", con filtros como el Reproductor JAT. */
class FotosActivity : Pantalla() {

    override val pestana = 2

    companion object {
        const val FOTO = 1; const val RAFAGA = 2; const val NOCHE = 3; const val MEJORADA = 4; const val ESCANEO = 5; const val CARICATURA = 6
        val NOMBRES = mapOf(FOTO to "Foto", RAFAGA to "Ráfaga", NOCHE to "Foto de noche", MEJORADA to "Foto mejorada", ESCANEO to "Escaneo", CARICATURA to "Caricatura")
    }

    private var todas: List<Entrada> = emptyList()
    private var vistas: List<Entrada> = emptyList()
    private var filtro = 0
    private val chips = ArrayList<TextView>()
    private val etiquetas = listOf("Todas", "Fotos", "Ráfagas", "🌙 Noche", "✨ Mejoradas", "📄 Escaneos", "🎨 Caricaturas")
    private lateinit var vacio: TextView
    private lateinit var adaptador: Adaptador

    private val cache = object : LruCache<Uri, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Uri, value: Bitmap) = value.byteCount
    }
    private val hilos = Executors.newFixedThreadPool(3)

    private val pedirPermiso = registerForActivityResult(ActivityResultContracts.RequestPermission()) { recargar() }
    private val confirmarBorrado = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { recargar() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        for ((i, t) in etiquetas.withIndex()) chips.add(chip(t) { filtro = i; filtrar() })
        vacio = texto("", 17f, GRIS).apply { gravity = Gravity.CENTER; setPadding(dp(20), dp(40), dp(20), dp(20)); visibility = View.GONE }
        adaptador = Adaptador()
        val listaV = ListView(this).apply {
            adapter = adaptador; divider = null; dividerHeight = 0
            setOnItemClickListener { _, _, pos, _ -> abrir(vistas[pos]) }
        }
        val cuerpo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(filaChips(chips))
            addView(vacio)
            addView(listaV, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        armar("Mis fotos", cuerpo, fab(R.drawable.ic_camara) { irA(0) })

        val permiso = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permiso) != PackageManager.PERMISSION_GRANTED) pedirPermiso.launch(permiso)
    }

    override fun onResume() {
        super.onResume()
        recargar()
    }

    override fun onDestroy() {
        super.onDestroy()
        hilos.shutdownNow()
    }

    private fun tipoDe(f: Foto): Int = when {
        f.ruta.contains("Escaneos") || f.nombre.startsWith("JAT_ESCANEO_") -> ESCANEO
        f.nombre.startsWith("JAT_RAFAGA_") -> RAFAGA
        f.nombre.startsWith("JAT_NOCHE_") -> NOCHE
        f.nombre.startsWith("JAT_MEJORADA_") -> MEJORADA
        f.nombre.startsWith("JAT_CARICATURA_") -> CARICATURA
        else -> FOTO
    }

    private fun recargar() {
        Thread {
            val fotos = Fotos.listar(this)
            val salida = ArrayList<Entrada>()
            val rafagas = LinkedHashMap<String, ArrayList<Foto>>()
            for (f in fotos) {
                val t = tipoDe(f)
                if (t == RAFAGA) {
                    val clave = f.nombre.substringBeforeLast('_') + "_"
                    val grupo = rafagas[clave]
                    if (grupo == null) {
                        val nuevo = arrayListOf(f); rafagas[clave] = nuevo
                        salida.add(Entrada(RAFAGA, f, nuevo, clave))
                    } else grupo.add(f)
                } else salida.add(Entrada(t, f, listOf(f), null))
            }
            runOnUiThread { todas = salida; filtrar() }
        }.start()
    }

    private fun filtrar() {
        vistas = if (filtro == 0) todas else todas.filter { it.tipo == filtro }
        chips.forEachIndexed { i, c ->
            pintarChip(c, i == filtro)
            val n = if (i == 0) todas.size else todas.count { it.tipo == i }
            c.text = if (n > 0) "${etiquetas[i]}  $n" else etiquetas[i]
        }
        vacio.visibility = if (vistas.isEmpty()) View.VISIBLE else View.GONE
        vacio.text = if (todas.isEmpty()) "Todavía no hay fotos.\nToca la cámara azul para tomar una." else "No hay fotos de este tipo."
        adaptador.notifyDataSetChanged()
    }

    private fun abrir(e: Entrada) {
        if (e.tipo == RAFAGA) startActivity(Intent(this, RafagaActivity::class.java).putExtra("rafaga", e.prefijo))
        else startActivity(Intent(this, VisorActivity::class.java).putExtra("uri", e.foto.uri.toString()))
    }

    private fun fecha(seg: Long) = SimpleDateFormat("d MMM yyyy · HH:mm", Locale("es")).format(Date(seg * 1000))

    private fun menu(ancla: View, e: Entrada) {
        val p = PopupMenu(this, ancla)
        p.menu.add(0, 1, 0, if (e.tipo == RAFAGA) "Enviar ráfaga" else "Enviar")
        p.menu.add(0, 2, 1, if (e.tipo == RAFAGA) "Borrar ráfaga (${e.fotos.size} fotos)" else "Borrar")
        p.setOnMenuItemClickListener {
            if (it.itemId == 1) enviar(e) else borrar(e)
            true
        }
        p.show()
    }

    private fun enviar(e: Entrada) {
        val uris = ArrayList(e.fotos.map { it.uri })
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        i.setType("image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, "Enviar"))
    }

    private fun borrar(e: Entrada) {
        AlertDialog.Builder(this)
            .setTitle(if (e.fotos.size > 1) "¿Borrar ${e.fotos.size} fotos?" else "¿Borrar esta foto?")
            .setMessage("No se puede recuperar.")
            .setPositiveButton("Sí, borrar") { _, _ ->
                Thread {
                    val pend = Fotos.borrar(this, e.fotos.map { it.uri })
                    runOnUiThread {
                        val pedido = if (pend.isNotEmpty()) Fotos.pedidoBorrar(this, pend) else null
                        if (pedido != null) confirmarBorrado.launch(IntentSenderRequest.Builder(pedido.intentSender).build())
                        else recargar()
                    }
                }.start()
            }.setNegativeButton("No", null).show()
    }

    private inner class Adaptador : BaseAdapter() {
        override fun getCount() = vistas.size
        override fun getItem(p: Int) = vistas[p]
        override fun getItemId(p: Int) = p.toLong()

        override fun getView(pos: Int, reciclada: View?, padre: ViewGroup): View {
            val fila = (reciclada as? FilaLista) ?: FilaLista(this@FotosActivity)
            val e = vistas[pos]
            fila.titulo.text = NOMBRES[e.tipo] ?: "Foto"
            fila.linea1.text = fecha(e.foto.fecha)
            fila.linea2.text = when (e.tipo) {
                RAFAGA -> "${e.fotos.size} fotos · toca para elegir la mejor ⭐"
                ESCANEO -> "Imágenes/JATCamara/Escaneos"
                else -> "Imágenes/JATCamara"
            }
            fila.menu.setOnClickListener { menu(fila.menu, e) }

            val uri = e.foto.uri
            fila.miniatura.tag = uri
            val b = cache.get(uri)
            if (b != null) fila.miniatura.setImageBitmap(b)
            else {
                fila.miniatura.setImageBitmap(null)
                hilos.execute {
                    val bmp = try { contentResolver.loadThumbnail(uri, Size(240, 240), null) } catch (_: Exception) { null }
                    if (bmp != null) {
                        cache.put(uri, bmp)
                        runOnUiThread { if (fila.miniatura.tag == uri) fila.miniatura.setImageBitmap(bmp) }
                    }
                }
            }
            return fila
        }
    }
}
