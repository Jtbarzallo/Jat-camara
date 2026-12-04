package ec.jat.camara

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Colores del Reproductor JAT
const val FONDO = 0xFFFBFBFC.toInt()
const val TARJETA = 0xFFF1F2F5.toInt()
const val AZUL = 0xFF1E3A8A.toInt()
const val AZUL_CLARO = 0xFFDCE4F4.toInt()
const val TEXTO = 0xFF1B1C20.toInt()
const val GRIS = 0xFF6B6F78.toInt()
const val SEL = 0xFFE6E8ED.toInt()
const val LINEA = 0xFFE3E5EA.toInt()
const val BARRA = 0xFFF2F3F6.toInt()
const val VERDE = 0xFF2EAF6B.toInt()
const val ROJO = 0xFFD93025.toInt()

/** Guarda los errores inesperados en un archivo (respaldo para revisar fallas). */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val f = File(getExternalFilesDir(null), "errores.txt")
                val hora = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                f.appendText("\n[$hora]\n" + android.util.Log.getStackTraceString(e))
            } catch (_: Exception) {}
            anterior?.uncaughtException(t, e)
        }
    }
}

/** Ajustes de la app. */
object Ajustes {
    private fun p(c: Context) = c.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    fun limiteRafaga(c: Context) = p(c).getInt("limite_rafaga", 20)
    fun setLimiteRafaga(c: Context, v: Int) = p(c).edit().putInt("limite_rafaga", v).apply()
    fun sonido(c: Context) = p(c).getBoolean("sonido", true)
    fun setSonido(c: Context, v: Boolean) = p(c).edit().putBoolean("sonido", v).apply()
    fun cuadricula(c: Context) = p(c).getBoolean("cuadricula", false)
    fun setCuadricula(c: Context, v: Boolean) = p(c).edit().putBoolean("cuadricula", v).apply()
    fun autoActualizar(c: Context) = p(c).getBoolean("auto_actualizar", true)
    fun setAutoActualizar(c: Context, v: Boolean) = p(c).edit().putBoolean("auto_actualizar", v).apply()
    fun fotosNoche(c: Context) = p(c).getInt("fotos_noche", 6)
    fun setFotosNoche(c: Context, v: Int) = p(c).edit().putInt("fotos_noche", v).apply()
    /** 0 = original, 1 = blanco y negro (imprimir), 2 = alto contraste (leer) */
    fun modoEscaneo(c: Context) = p(c).getInt("modo_escaneo", 2)
    fun setModoEscaneo(c: Context, v: Int) = p(c).edit().putInt("modo_escaneo", v).apply()
    /** 0 = PDF, 1 = imagen, 2 = los dos */
    fun formatoEscaneo(c: Context) = p(c).getInt("formato_escaneo", 0)
    fun setFormatoEscaneo(c: Context, v: Int) = p(c).edit().putInt("formato_escaneo", v).apply()
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.texto(t: CharSequence, sp: Float = 18f, color: Int = TEXTO, negrita: Boolean = false): TextView =
    TextView(this).apply {
        text = t
        textSize = sp
        setTextColor(color)
        if (negrita) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    }

fun fondoRedondo(color: Int, radio: Float, borde: Int = 0, colorBorde: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radio
    if (borde > 0) setStroke(borde, colorBorde)
}

fun circulo(color: Int, borde: Int = 0, colorBorde: Int = 0) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL; setColor(color)
    if (borde > 0) setStroke(borde, colorBorde)
}

/** Botón grande. primario = azul marino como "Mezcla DJ"; si no, gris claro. */
fun Context.boton(t: String, primario: Boolean = false, accion: () -> Unit): TextView =
    texto(t, 18f, if (primario) Color.WHITE else TEXTO, true).apply {
        gravity = Gravity.CENTER
        background = fondoRedondo(if (primario) AZUL else SEL, dp(14).toFloat())
        setPadding(dp(14), dp(14), dp(14), dp(14))
        setOnClickListener { accion() }
    }

/** Chip redondeado como los filtros del reproductor (Todas, Mezcla DJ, Género…). */
fun Context.chip(t: CharSequence, accion: () -> Unit): TextView = texto(t, 17f).apply {
    gravity = Gravity.CENTER
    setPadding(dp(16), dp(10), dp(16), dp(10))
    setOnClickListener { accion() }
    pintarChip(this, false)
}

fun pintarChip(v: TextView, activo: Boolean) {
    v.background = fondoRedondo(if (activo) AZUL else SEL, v.context.dp(22).toFloat())
    v.setTextColor(if (activo) Color.WHITE else TEXTO)
}

/** Fila de chips que se desliza a los lados. */
fun Context.filaChips(chips: List<TextView>): HorizontalScrollView {
    val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(6), dp(12), dp(6)) }
    for (c in chips) fila.addView(c, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
    return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(fila) }
}

fun Context.icono(res: Int, color: Int = TEXTO, lado: Int = 26): ImageView = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(color)
    layoutParams = LinearLayout.LayoutParams(dp(lado), dp(lado))
}

/** Botón redondo azul (como el botón de mezclar del reproductor). */
fun Context.fab(res: Int, accion: () -> Unit): ImageView = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(Color.WHITE)
    background = circulo(AZUL)
    elevation = dp(4).toFloat()
    setPadding(dp(15), dp(15), dp(15), dp(15))
    setOnClickListener { accion() }
}

fun Context.tarjeta(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    background = fondoRedondo(TARJETA, dp(18).toFloat())
    setPadding(dp(18), dp(16), dp(18), dp(18))
}

/** Fila de lista: miniatura redondeada, título en negrita y detalles en gris. */
class FilaLista(c: Context) : LinearLayout(c) {
    val miniatura = ImageView(c).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = fondoRedondo(SEL, c.dp(10).toFloat())
        clipToOutline = true
    }
    val titulo = c.texto("", 21f, TEXTO, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    val linea1 = c.texto("", 17f, GRIS).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    val linea2 = c.texto("", 16f, GRIS).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    val menu = c.icono(R.drawable.ic_puntos, TEXTO, 48).apply { setPadding(c.dp(10), c.dp(10), c.dp(10), c.dp(10)) }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(c.dp(14), c.dp(12), c.dp(6), c.dp(12))
        addView(miniatura, LayoutParams(c.dp(84), c.dp(84)))
        val textos = LinearLayout(c).apply {
            orientation = VERTICAL; setPadding(c.dp(16), 0, c.dp(4), 0)
            addView(titulo); addView(linea1); addView(linea2)
        }
        addView(textos, LayoutParams(0, -2, 1f))
        addView(menu)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val p = Paint().apply { color = LINEA }
        canvas.drawRect(0f, height - context.dp(1).toFloat(), width.toFloat(), height.toFloat(), p)
    }
}

/** Olas verdes de la firma JanOceans. */
class Olas(c: Context) : View(c) {
    private val p1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = VERDE; strokeWidth = c.dp(3).toFloat(); strokeCap = Paint.Cap.ROUND
    }
    private val p2 = Paint(p1).apply { alpha = 128 }
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        fun ola(y: Float, p: Paint) {
            val path = Path(); path.moveTo(w * 0.06f, y)
            val paso = w * 0.22f
            var x = w * 0.06f; var arriba = true
            for (i in 0 until 4) {
                path.quadTo(x + paso / 2, if (arriba) y - h * 0.25f else y + h * 0.25f, x + paso, y)
                x += paso; arriba = !arriba
            }
            canvas.drawPath(path, p)
        }
        ola(h * 0.36f, p1); ola(h * 0.72f, p2)
    }
}

/** Firma igual a la del Reproductor JAT: tarjeta blanca, olas verdes, "Jan" en verde. */
fun Context.firma(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    background = fondoRedondo(Color.WHITE, dp(14).toFloat())
    elevation = dp(2).toFloat()
    setPadding(dp(18), dp(12), dp(18), dp(12))
    addView(Olas(context), LinearLayout.LayoutParams(dp(46), dp(28)).apply { marginEnd = dp(12) })
    val logo = SpannableStringBuilder("JanOceans").apply {
        setSpan(ForegroundColorSpan(VERDE), 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    addView(LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(texto(logo, 20f, 0xFF1A1A2E.toInt(), true))
        addView(texto("JAT – Jorge Andrés Toledo · Cuenca, Ecuador · Dic 2026", 13f, 0xFF4A5160.toInt()))
    })
}

fun Context.versionApp(): String = try {
    packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"
} catch (_: Exception) { "1.0" }

/**
 * Pantalla con el estilo del Reproductor JAT: barra de arriba con título grande,
 * contenido y barra de abajo (Cámara · Escanear · Fotos · Ajustes).
 */
abstract class Pantalla : ComponentActivity() {

    /** Pestaña de la barra de abajo (0..3) o null si es una pantalla interna. */
    open val pestana: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = pestana
        if (p != null && p != 0) {
            // Atrás en Escanear/Fotos/Ajustes vuelve a la cámara
            onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = irA(0)
            })
        }
    }

    fun armar(titulo: String, cuerpo: View, accion: View? = null): TextView {
        val raiz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(FONDO) }

        val arriba = object : LinearLayout(this) {
            override fun dispatchDraw(canvas: Canvas) {
                super.dispatchDraw(canvas)
                canvas.drawRect(0f, height - dp(1).toFloat(), width.toFloat(), height.toFloat(), Paint().apply { color = LINEA })
            }
        }.apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(8), dp(12), dp(8))
            minimumHeight = dp(76)
        }
        if (pestana == null) {
            arriba.addView(icono(R.drawable.ic_atras, TEXTO, 52).apply {
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener { onBackPressedDispatcher.onBackPressed() }
            })
        }
        val t = texto(titulo, 26f, TEXTO, true).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(if (pestana == null) 6 else 14), 0, 0, 0)
        }
        arriba.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        if (accion != null) arriba.addView(accion, LinearLayout.LayoutParams(dp(58), dp(58)))
        raiz.addView(arriba)

        raiz.addView(cuerpo, LinearLayout.LayoutParams(-1, 0, 1f))
        pestana?.let { raiz.addView(barraInferior(it)) }
        setContentView(raiz)
        return t
    }

    private fun barraInferior(actual: Int): LinearLayout {
        val barra = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(BARRA)
            setPadding(0, dp(10), 0, dp(10))
        }
        val items = listOf(
            Pair(R.drawable.ic_camara, "Cámara"), Pair(R.drawable.ic_documento, "Escanear"),
            Pair(R.drawable.ic_fotos, "Fotos"), Pair(R.drawable.ic_ajustes, "Ajustes")
        )
        for ((i, par) in items.withIndex()) {
            val activo = i == actual
            val pil = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                if (activo) background = fondoRedondo(AZUL_CLARO, dp(18).toFloat())
                addView(icono(par.first, if (activo) AZUL else GRIS, 28))
            }
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                addView(pil, LinearLayout.LayoutParams(dp(70), dp(36)))
                addView(texto(par.second, 15f, if (activo) TEXTO else GRIS, activo).apply {
                    gravity = Gravity.CENTER; setPadding(0, dp(5), 0, 0)
                })
                setOnClickListener { irA(i) }
            }
            barra.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        }
        return barra
    }

    fun irA(i: Int) {
        if (i == pestana) return
        val destino = when (i) {
            0 -> MainActivity::class.java
            1 -> EscanerActivity::class.java
            2 -> FotosActivity::class.java
            else -> AjustesActivity::class.java
        }
        startActivity(Intent(this, destino))
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}

fun colorConAlfa(color: Int, alfa: Int) = Color.argb(alfa, Color.red(color), Color.green(color), Color.blue(color))
