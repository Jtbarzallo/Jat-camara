package ec.jat.camara

import android.app.Application
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val VERDE = 0xFF2ECC71.toInt()
const val VERDE_OSCURO = 0xFF1E9E57.toInt()
const val FONDO = 0xFF0F1524.toInt()
const val PANEL = 0xFF1B2333.toInt()
const val TEXTO = 0xFFF2F5FA.toInt()
const val GRIS = 0xFFA9B3C4.toInt()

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
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.texto(t: CharSequence, sp: Float = 18f, color: Int = TEXTO, negrita: Boolean = false): TextView =
    TextView(this).apply {
        text = t
        textSize = sp
        setTextColor(color)
        if (negrita) setTypeface(typeface, Typeface.BOLD)
    }

fun fondoRedondo(color: Int, radio: Float, borde: Int = 0, colorBorde: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radio
    if (borde > 0) setStroke(borde, colorBorde)
}

/** Botón grande y fácil de ver. */
fun Context.boton(t: String, color: Int = PANEL, colorTexto: Int = TEXTO, accion: () -> Unit): TextView =
    texto(t, 18f, colorTexto, true).apply {
        gravity = Gravity.CENTER
        background = fondoRedondo(color, dp(14).toFloat())
        setPadding(dp(14), dp(14), dp(14), dp(14))
        setOnClickListener { accion() }
    }

/** Olas verdes de la firma JanOceans. */
class Olas(c: Context) : View(c) {
    private val p1 = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = VERDE; strokeWidth = c.dp(3).toFloat() }
    private val p2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = VERDE_OSCURO; strokeWidth = c.dp(2).toFloat(); alpha = 180 }
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        fun ola(y: Float, p: Paint) {
            val path = Path(); path.moveTo(0f, y)
            val paso = w / 6f
            var x = 0f; var arriba = true
            while (x < w) {
                path.quadTo(x + paso / 2, if (arriba) y - h * 0.35f else y + h * 0.35f, x + paso, y)
                x += paso; arriba = !arriba
            }
            canvas.drawPath(path, p)
        }
        ola(h * 0.4f, p1); ola(h * 0.75f, p2)
    }
}

/** Firma: olas verdes, "JanOceans" ("Jan" en verde) y autor. */
fun Context.firma(version: String): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER_HORIZONTAL
    setPadding(0, dp(20), 0, dp(20))
    addView(Olas(context), LinearLayout.LayoutParams(dp(160), dp(26)))
    val logo = SpannableStringBuilder("JanOceans").apply {
        setSpan(ForegroundColorSpan(VERDE), 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(StyleSpan(Typeface.BOLD), 0, 9, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    addView(texto(logo, 24f).apply { gravity = Gravity.CENTER })
    addView(texto("JAT – Jorge Andrés Toledo · Cuenca, Ecuador · diciembre 2026", 15f, GRIS).apply { gravity = Gravity.CENTER })
    addView(texto("Cámara JAT  v$version", 18f, TEXTO, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) })
}

fun Context.versionApp(): String = try {
    packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"
} catch (_: Exception) { "1.0" }

fun colorTransparente(a: Int, color: Int) = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
