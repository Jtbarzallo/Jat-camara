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
class VisorActivity : ComponentActivity() {

    private var prefijo: String? = null
    private var fotos: List<Foto> = emptyList()
    private var indice = 0

    private lateinit var imagen: ImageView
    private lateinit var contador: TextView
    private lateinit var barraNormal: LinearLayout
    private lateinit var panelMejorar: LinearLayout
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
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        prefijo = intent.getStringExtra("prefijo")
        indice = intent.getIntExtra("indice", 0)

        val raiz = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        imagen = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        raiz.addView(imagen, FrameLayout.LayoutParams(-1, -1))

        cargando = texto("", 22f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setShadowLayer(10f, 0f, 0f, Color.BLACK); visibility = View.GONE
        }
        raiz.addView(cargando, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))

        val arriba = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0x99000000.toInt()); setPadding(dp(10), dp(32), dp(10), dp(8))
        }
        arriba.addView(boton("◀ Volver") { atras() })
        contador = texto("", 20f, TEXTO, true).apply { setPadding(dp(14), 0, 0, 0) }
        arriba.addView(contador)
        raiz.addView(arriba, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        // Botones de abajo
        barraNormal = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0x99000000.toInt()); setPadding(dp(6), dp(8), dp(6), dp(18))
        }
        val lp = { LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) } }
        barraNormal.addView(boton("◀") { mover(-1) }, lp())
        barraNormal.addView(boton("✨\nMejorar", VERDE_OSCURO) { abrirMejorar() }, lp())
        barraNormal.addView(boton("📤\nEnviar") { compartir() }, lp())
        barraNormal.addView(boton("🗑\nBorrar") { borrar() }, lp())
        barraNormal.addView(boton("▶") { mover(1) }, lp())
        raiz.addView(barraNormal, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        panelMejorar = construirPanel()
        panelMejorar.visibility = View.GONE
        raiz.addView(panelMejorar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        setContentView(raiz)

        // Deslizar a los lados = otra foto
        val gestos = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (panelMejorar.visibility == View.VISIBLE || e1 == null) return false
                val dx = e2.x - e1.x
                if (abs(dx) > dp(80) && abs(dx) > abs(e2.y - e1.y)) { mover(if (dx < 0) 1 else -1); return true }
                return false
            }
        })
        imagen.setOnTouchListener { _, e -> gestos.onTouchEvent(e) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = atras()
        })

        recargar(null)
    }

    override fun onDestroy() {
        super.onDestroy()
        hilo.shutdownNow()
    }

    private fun atras() {
        if (panelMejorar.visibility == View.VISIBLE) cerrarMejorar() else finish()
    }

    private fun recargar(mostrar: Uri?) {
        Thread {
            val lista = Fotos.listar(this, prefijo)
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
        contador.text = "${indice + 1} / ${fotos.size}"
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
            background = fondoRedondo(0xEE121721.toInt(), dp(18).toFloat())
            setPadding(dp(14), dp(12), dp(14), dp(18))
        }
        p.addView(texto("✨ Mejorar foto", 22f, VERDE, true))
        fila(p, "brillo", "☀ Brillo", -100, 100)
        fila(p, "contraste", "◐ Contraste", -100, 100)
        fila(p, "color", "🎨 Color", -100, 100)
        fila(p, "nitidez", "🔍 Nitidez", 0, 100)

        val f1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        f1.addView(boton("✨ Automático", VERDE, Color.BLACK) {
            ajuste = Ajuste(brillo = 0, contraste = 10, color = 15, nitidez = 35, auto = true)
            ponerBarras(); vistaPrevia()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        f1.addView(boton("↺ Original") {
            ajuste = Ajuste(); ponerBarras(); vistaPrevia()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        p.addView(f1)

        val f2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        f2.addView(boton("✖ Cancelar") { cerrarMejorar() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        f2.addView(boton("💾 Guardar copia", VERDE_OSCURO) { guardarMejorada() }, LinearLayout.LayoutParams(0, -2, 1f))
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
}
