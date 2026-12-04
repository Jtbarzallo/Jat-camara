package ec.jat.camara

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import org.json.JSONObject

/** Ventanas de "hay versión nueva" y barra de descarga. */
object ActualizarUI {

    fun revisar(a: Activity, silencioso: Boolean, estado: ((String) -> Unit)? = null) {
        estado?.invoke("Buscando versión nueva…")
        Actualizador.buscar(a) { json ->
            a.runOnUiThread {
                if (a.isFinishing || a.isDestroyed) return@runOnUiThread
                val j = JSONObject(json)
                if (!j.optBoolean("ok")) {
                    estado?.invoke("Sin conexión con GitHub")
                    if (!silencioso) Toast.makeText(a, "Sin conexión con GitHub", Toast.LENGTH_LONG).show()
                } else if (j.optBoolean("hay")) {
                    estado?.invoke("Hay versión nueva: v" + j.optString("nueva"))
                    preguntar(a, j)
                } else {
                    estado?.invoke("Tienes la última versión (v" + j.optString("actual") + ")")
                }
            }
        }
    }

    private fun preguntar(a: Activity, j: JSONObject) {
        val notas = j.optString("notas").ifBlank { "Mejoras y arreglos." }
        AlertDialog.Builder(a)
            .setTitle("Nueva versión de Cámara JAT: v" + j.optString("nueva"))
            .setMessage("Tienes la v" + j.optString("actual") + ".\n\nNovedades:\n" + notas)
            .setPositiveButton("Actualizar") { _, _ -> descargar(a, j.optString("url")) }
            .setNegativeButton("Después", null)
            .show()
    }

    private fun descargar(a: Activity, url: String) {
        val txt = a.texto("Descargando… 0 %", 18f)
        val barra = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val caja = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(a.dp(22), a.dp(16), a.dp(22), a.dp(8))
            addView(txt); addView(barra)
        }
        val d = AlertDialog.Builder(a).setTitle("Actualizando Cámara JAT").setView(caja)
            .setNegativeButton("Cerrar", null).show()
        Actualizador.descargarEInstalar(a, url) { json ->
            a.runOnUiThread {
                val e = JSONObject(json)
                val pct = e.optInt("pct")
                when (e.optString("estado")) {
                    "permiso" -> txt.text = "Android pide permiso: activa \"Permitir de esta fuente\" para Cámara JAT, vuelve y toca Actualizar otra vez."
                    "descargando" -> { barra.progress = pct; txt.text = "Descargando… $pct %" }
                    "instalando" -> { barra.progress = 100; txt.text = "Abriendo el instalador…"; d.dismiss() }
                    "error" -> txt.text = "No se pudo descargar. Revisa el internet e intenta de nuevo."
                }
            }
        }
    }
}

class AjustesActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = FONDO
        window.navigationBarColor = FONDO

        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(36), dp(18), dp(18))
        }
        val scroll = ScrollView(this).apply { setBackgroundColor(FONDO); addView(caja) }

        val arriba = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        arriba.addView(boton("◀ Volver") { finish() })
        arriba.addView(texto("  ⚙ Ajustes", 26f, TEXTO, true))
        caja.addView(arriba)

        titulo(caja, "Ráfaga: máximo de fotos")
        opciones(caja, listOf(10, 20, 30, 50), Ajustes.limiteRafaga(this)) { Ajustes.setLimiteRafaga(this, it) }
        nota(caja, "Mantén apretado el botón para disparar. Se detiene al soltar o al llegar a este número.")

        titulo(caja, "🌙 Modo noche: fotos que junta")
        opciones(caja, listOf(4, 6, 8), Ajustes.fotosNoche(this)) { Ajustes.setFotosNoche(this, it) }
        nota(caja, "Más fotos = menos granitos, pero hay que sostener el celular quieto más tiempo.")

        titulo(caja, "Cámara")
        interruptor(caja, "Sonido al tomar la foto", Ajustes.sonido(this)) { Ajustes.setSonido(this, it) }
        interruptor(caja, "Rejilla para encuadrar", Ajustes.cuadricula(this)) { Ajustes.setCuadricula(this, it) }

        titulo(caja, "Actualizaciones")
        interruptor(caja, "Buscar versión nueva al abrir", Ajustes.autoActualizar(this)) { Ajustes.setAutoActualizar(this, it) }
        val estado = texto("Versión instalada: v" + versionApp(), 16f, GRIS)
        caja.addView(boton("🔄 Buscar actualización ahora", VERDE_OSCURO) {
            ActualizarUI.revisar(this, silencioso = false) { estado.text = it }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        caja.addView(estado.apply { setPadding(0, dp(8), 0, 0) })

        titulo(caja, "Respaldo")
        nota(caja, "Tus fotos se guardan en la galería, carpeta Imágenes/JATCamara. No se borran si desinstalas la app o borras sus datos.")

        caja.addView(firma(versionApp()))
        setContentView(scroll)
    }

    private fun titulo(caja: LinearLayout, t: String) =
        caja.addView(texto(t, 20f, VERDE, true).apply { setPadding(0, dp(22), 0, dp(8)) })

    private fun nota(caja: LinearLayout, t: String) =
        caja.addView(texto(t, 15f, GRIS).apply { setPadding(0, dp(6), 0, 0) })

    private fun opciones(caja: LinearLayout, valores: List<Int>, actual: Int, elegir: (Int) -> Unit) {
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val botones = ArrayList<TextView>()
        fun pintar(sel: Int) {
            for ((i, b) in botones.withIndex()) {
                val activo = valores[i] == sel
                b.background = fondoRedondo(if (activo) VERDE else PANEL, dp(14).toFloat())
                b.setTextColor(if (activo) Color.BLACK else TEXTO)
            }
        }
        for (v in valores) {
            val b = boton("$v") { elegir(v); pintar(v) }
            botones.add(b)
            fila.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        }
        pintar(actual)
        caja.addView(fila)
    }

    private fun interruptor(caja: LinearLayout, t: String, valor: Boolean, cambiar: (Boolean) -> Unit) {
        val s = Switch(this).apply {
            text = t; textSize = 18f; setTextColor(TEXTO); isChecked = valor
            setPadding(0, dp(10), 0, dp(10))
            setOnCheckedChangeListener { _, v -> cambiar(v) }
        }
        caja.addView(s, LinearLayout.LayoutParams(-1, -2))
    }
}
