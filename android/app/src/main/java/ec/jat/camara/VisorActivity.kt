package ec.jat.camara

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

/** Ver una foto en grande, compartirla, borrarla o mejorarla. */
class VisorActivity : Pantalla() {

    private var prefijo: String? = null
    private var carpeta = Fotos.CARPETA
    private var primera: Uri? = null
    private var fotos: List<Foto> = emptyList()
    private var indice = 0

    private lateinit var imagen: ImageView
    private lateinit var contador: TextView
    private lateinit var barraNormal: LinearLayout
    private lateinit var panelMejorar: LinearLayout
    private lateinit var panelCaricatura: LinearLayout
    private lateinit var chipDibujo: TextView
    private lateinit var chipIa: TextView
    private lateinit var estadoCaricatura: TextView
    private var caricatura: Bitmap? = null
    private var procesando = false
    private lateinit var cargando: TextView

    // Editor
    private var base: Bitmap? = null
    private var ajuste = Ajuste()
    private val barras = HashMap<String, SeekBar>()
    private val valores = HashMap<String, TextView>()
    private var moviendoBarras = false
    private val hilo = Executors.newSingleThreadExecutor()
    private val manejador = Handler(Looper.getMainLooper())
    private var turno = 0

    private val confirmarBorrado = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        recargar(null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefijo = intent.getStringExtra("prefijo")
        carpeta = intent.getStringExtra("carpeta") ?: Fotos.CARPETA
        primera = intent.getStringExtra("uri")?.let { Uri.parse(it) }

        val zona = FrameLayout(this).apply { setBackgroundColor(TARJETA) }
        imagen = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        zona.addView(imagen, FrameLayout.LayoutParams(-1, -1))
        cargando = texto("", 22f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = fondoRedondo(AZUL, dp(16).toFloat())
            setPadding(dp(20), dp(14), dp(20), dp(14)); visibility = View.GONE
        }
        zona.addView(cargando, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        // Botones de abajo
        barraNormal = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(10), dp(8), dp(14))
        }
        val lp = { LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), 0, dp(4), 0) } }
        val fila1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fila1.addView(boton("◀") { mover(-1) }, LinearLayout.LayoutParams(dp(64), -2).apply { setMargins(dp(4), 0, dp(4), 0) })
        fila1.addView(boton("✨ Mejorar", true) { abrirMejorar() }, lp())
        fila1.addView(boton("🎨 Caricatura", true) { abrirCaricatura() }, lp())
        fila1.addView(boton("▶") { mover(1) }, LinearLayout.LayoutParams(dp(64), -2).apply { setMargins(dp(4), 0, dp(4), 0) })
        val fila2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        fila2.addView(boton("📤 Enviar") { compartir() }, lp())
        fila2.addView(boton("🗑 Borrar") { borrar() }, lp())
        barraNormal.addView(fila1); barraNormal.addView(fila2)

        panelMejorar = construirPanel()
        panelMejorar.visibility = View.GONE
        panelCaricatura = construirPanelCaricatura()
        panelCaricatura.visibility = View.GONE

        val cuerpo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(zona, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(barraNormal)
            addView(panelMejorar)
            addView(panelCaricatura)
        }
        contador = armar("Foto", cuerpo)

        // Deslizar a los lados = otra foto
        val gestos = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (panelMejorar.visibility == View.VISIBLE || panelCaricatura.visibility == View.VISIBLE || e1 == null) return false
                val dx = e2.x - e1.x
                if (abs(dx) > dp(80) && abs(dx) > abs(e2.y - e1.y)) { mover(if (dx < 0) 1 else -1); return true }
                return false
            }
        })
        imagen.setOnTouchListener { _, e -> gestos.onTouchEvent(e) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = atras()
        })

        recargar(primera)
    }

    override fun onDestroy() {
        super.onDestroy()
        hilo.shutdownNow()
    }

    private fun atras() {
        if (panelMejorar.visibility == View.VISIBLE) cerrarMejorar()
        else if (panelCaricatura.visibility == View.VISIBLE) cerrarCaricatura()
        else finish()
    }

    private fun recargar(mostrar: Uri?) {
        Thread {
            val lista = Fotos.listar(this, prefijo, carpeta)
            runOnUiThread {
                fotos = lista
                if (fotos.isEmpty()) { finish(); return@runOnUiThread }
                if (mostrar != null) {
                    val i = fotos.indexOfFirst { it.uri == mostrar }
                    if (i >= 0) indice = i
                }
                indice = indice.coerceIn(0, fotos.size - 1)
                mostrarFoto()
            }
        }.start()
    }

    private fun mover(d: Int) {
        if (fotos.isEmpty()) return
        val n = indice + d
        if (n < 0 || n >= fotos.size) return
        indice = n; mostrarFoto()
    }

    private fun mostrarFoto() {
        val f = fotos[indice]
        contador.text = "Foto ${indice + 1} de ${fotos.size}"
        val pedido = ++turno
        Thread {
            val bmp = Fotos.cargar(this, f.uri, 2048)
            runOnUiThread { if (pedido == turno) imagen.setImageBitmap(bmp) }
        }.start()
    }

    private fun compartir() {
        val f = fotos.getOrNull(indice) ?: return
        val i = Intent(Intent.ACTION_SEND).setType("image/jpeg")
            .putExtra(Intent.EXTRA_STREAM, f.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, "Enviar foto"))
    }

    private fun borrar() {
        val f = fotos.getOrNull(indice) ?: return
        AlertDialog.Builder(this).setTitle("¿Borrar esta foto?").setMessage("No se puede recuperar.")
            .setPositiveButton("Sí, borrar") { _, _ ->
                Thread {
                    val pend = Fotos.borrar(this, listOf(f.uri))
                    runOnUiThread {
                        val pedido = if (pend.isNotEmpty()) Fotos.pedidoBorrar(this, pend) else null
                        if (pedido != null) confirmarBorrado.launch(IntentSenderRequest.Builder(pedido.intentSender).build())
                        else recargar(null)
                    }
                }.start()
            }.setNegativeButton("No", null).show()
    }

    // ---------------------------------------------------------------- Mejorar

    private fun construirPanel(): LinearLayout {
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = fondoRedondo(TARJETA, dp(18).toFloat())
            setPadding(dp(14), dp(12), dp(14), dp(18))
        }
        p.addView(texto("✨ Mejorar foto", 22f, AZUL, true))
        fila(p, "brillo", "☀ Brillo", -100, 100)
        fila(p, "contraste", "◐ Contraste", -100, 100)
        fila(p, "color", "🎨 Color", -100, 100)
        fila(p, "nitidez", "🔍 Nitidez", 0, 100)

        val f1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        f1.addView(boton("✨ Automático", true) {
            ajuste = Ajuste(brillo = 0, contraste = 10, color = 15, nitidez = 35, auto = true)
            ponerBarras(); vistaPrevia()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        f1.addView(boton("↺ Original") {
            ajuste = Ajuste(); ponerBarras(); vistaPrevia()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        p.addView(f1)

        val f2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        f2.addView(boton("✖ Cancelar") { cerrarMejorar() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        f2.addView(boton("💾 Guardar copia", true) { guardarMejorada() }, LinearLayout.LayoutParams(0, -2, 1f))
        p.addView(f2)
        return p
    }

    private fun fila(p: LinearLayout, clave: String, nombre: String, mn: Int, mx: Int) {
        val f = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        f.addView(texto(nombre, 17f, TEXTO, true), LinearLayout.LayoutParams(dp(130), -2))
        val s = SeekBar(this).apply { max = mx - mn }
        val v = texto("0", 17f, TEXTO, true).apply { gravity = Gravity.END }
        s.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, prog: Int, deUsuario: Boolean) {
                val valor = prog + mn
                v.text = "$valor"
                if (moviendoBarras) return
                ajuste = when (clave) {
                    "brillo" -> ajuste.copy(brillo = valor)
                    "contraste" -> ajuste.copy(contraste = valor)
                    "color" -> ajuste.copy(color = valor)
                    else -> ajuste.copy(nitidez = valor)
                }
                vistaPrevia()
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        s.tag = mn
        barras[clave] = s; valores[clave] = v
        f.addView(s, LinearLayout.LayoutParams(0, dp(48), 1f))
        f.addView(v, LinearLayout.LayoutParams(dp(48), -2))
        p.addView(f)
    }

    private fun ponerBarras() {
        moviendoBarras = true
        fun pon(clave: String, valor: Int) { val s = barras[clave] ?: return; s.progress = valor - (s.tag as Int) }
        pon("brillo", ajuste.brillo); pon("contraste", ajuste.contraste)
        pon("color", ajuste.color); pon("nitidez", ajuste.nitidez)
        moviendoBarras = false
    }

    private fun abrirMejorar() {
        val f = fotos.getOrNull(indice) ?: return
        ajuste = Ajuste(); ponerBarras()
        barraNormal.visibility = View.GONE
        panelMejorar.visibility = View.VISIBLE
        Thread {
            val b = Fotos.cargar(this, f.uri, 1280)
            runOnUiThread { base = b; if (b != null) imagen.setImageBitmap(b) }
        }.start()
    }

    private fun cerrarMejorar() {
        panelMejorar.visibility = View.GONE
        barraNormal.visibility = View.VISIBLE
        base = null
        mostrarFoto()
    }

    private val calcular = Runnable {
        val b = base ?: return@Runnable
        val a = ajuste
        val pedido = ++turno
        hilo.execute {
            val r = try { Mejora.aplicar(b, a) } catch (_: OutOfMemoryError) { null }
            runOnUiThread { if (pedido == turno && r != null && panelMejorar.visibility == View.VISIBLE) imagen.setImageBitmap(r) }
        }
    }

    private fun vistaPrevia() {
        manejador.removeCallbacks(calcular)
        manejador.postDelayed(calcular, 120)
    }

    private fun guardarMejorada() {
        val f = fotos.getOrNull(indice) ?: return
        val a = ajuste
        cargando.text = "Guardando…"; cargando.visibility = View.VISIBLE
        Thread {
            var uri: Uri? = null
            try {
                val grande = Fotos.cargar(this, f.uri, 4096)
                if (grande != null) {
                    val r = Mejora.aplicar(grande, a)
                    grande.recycle()
                    val hora = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    uri = Fotos.guardarBitmap(this, r, "JAT_MEJORADA_$hora")
                    r.recycle()
                }
            } catch (_: OutOfMemoryError) {
            } catch (_: Exception) {}
            runOnUiThread {
                cargando.visibility = View.GONE
                if (uri == null) { Toast.makeText(this, "No se pudo guardar", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                Toast.makeText(this, "Copia mejorada guardada ✓ (la original no se tocó)", Toast.LENGTH_LONG).show()
                panelMejorar.visibility = View.GONE
                barraNormal.visibility = View.VISIBLE
                base = null
                if (prefijo != null) mostrarFoto() else recargar(uri)
            }
        }.start()
    }

    // ---------------------------------------------------------------- Caricatura

    private fun construirPanelCaricatura(): LinearLayout {
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = fondoRedondo(TARJETA, dp(18).toFloat())
            setPadding(dp(14), dp(12), dp(14), dp(18))
        }
        p.addView(texto("🎨 Caricatura", 22f, AZUL, true))
        chipDibujo = chip("🖍 Dibujo (rápido)") { hacerCaricatura(false) }
        chipIa = chip("🤖 Con IA (unos segundos)") { hacerCaricatura(true) }
        p.addView(filaChips(listOf(chipDibujo, chipIa)).apply { setPadding(0, dp(6), 0, 0) })
        estadoCaricatura = texto("Elige un estilo.", 17f, GRIS).apply { setPadding(dp(4), dp(6), 0, dp(4)) }
        p.addView(estadoCaricatura)
        val f = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        f.addView(boton("✖ Cancelar") { cerrarCaricatura() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        f.addView(boton("💾 Guardar copia", true) { guardarCaricatura() }, LinearLayout.LayoutParams(0, -2, 1f))
        p.addView(f)
        return p
    }

    private fun abrirCaricatura() {
        if (fotos.getOrNull(indice) == null) return
        caricatura = null
        pintarChip(chipDibujo, false); pintarChip(chipIa, false)
        estadoCaricatura.text = "Elige un estilo."
        barraNormal.visibility = View.GONE
        panelCaricatura.visibility = View.VISIBLE
    }

    private fun cerrarCaricatura() {
        if (procesando) return
        panelCaricatura.visibility = View.GONE
        barraNormal.visibility = View.VISIBLE
        caricatura = null
        mostrarFoto()
    }

    private fun hacerCaricatura(conIa: Boolean) {
        val f = fotos.getOrNull(indice) ?: return
        if (procesando) return
        procesando = true
        pintarChip(chipDibujo, !conIa); pintarChip(chipIa, conIa)
        estadoCaricatura.text = if (conIa) "La IA está dibujando…" else "Dibujando…"
        cargando.text = "🎨 Trabajando…"; cargando.visibility = View.VISIBLE
        Thread {
            var r: Bitmap? = null
            var error = false
            try {
                val base = Fotos.cargar(this, f.uri, if (conIa) 1280 else 1600)
                if (base != null) {
                    r = if (conIa) Caricatura.ia(this, base) { hecho, total ->
                        runOnUiThread { cargando.text = "🤖 ${hecho * 100 / total} %" }
                    } else Caricatura.dibujo(base)
                    if (r !== base) base.recycle()
                }
            } catch (_: OutOfMemoryError) { error = true } catch (_: Exception) { error = true }
            runOnUiThread {
                procesando = false
                cargando.visibility = View.GONE
                if (r == null || error) {
                    estadoCaricatura.text = "No se pudo hacer la caricatura. Intenta otra vez."
                } else {
                    caricatura = r
                    imagen.setImageBitmap(r)
                    estadoCaricatura.text = if (conIa) "Listo ✓ Si te gusta, toca Guardar copia." else "Listo ✓ Prueba también \"Con IA\" o guarda la copia."
                }
            }
        }.start()
    }

    private fun guardarCaricatura() {
        val c = caricatura
        if (c == null || procesando) {
            Toast.makeText(this, "Primero elige un estilo", Toast.LENGTH_SHORT).show(); return
        }
        procesando = true
        cargando.text = "Guardando…"; cargando.visibility = View.VISIBLE
        Thread {
            val hora = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val uri = Fotos.guardarBitmap(this, c, "JAT_CARICATURA_$hora")
            runOnUiThread {
                procesando = false
                cargando.visibility = View.GONE
                if (uri == null) { Toast.makeText(this, "No se pudo guardar", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                Toast.makeText(this, "Caricatura guardada ✓ (la original no se tocó)", Toast.LENGTH_LONG).show()
                panelCaricatura.visibility = View.GONE
                barraNormal.visibility = View.VISIBLE
                caricatura = null
                if (prefijo != null || carpeta != Fotos.CARPETA) mostrarFoto() else recargar(uri)
            }
        }.start()
    }
}
