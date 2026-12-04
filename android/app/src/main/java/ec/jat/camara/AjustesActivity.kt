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
            .setTitle("Nueva versión de JAT Cámara: v" + j.optString("nueva"))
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
        val d = AlertDialog.Builder(a).setTitle("Actualizando JAT Cámara").setView(caja)
            .setNegativeButton("Cerrar", null).show()
        Actualizador.descargarEInstalar(a, url) { json ->
            a.runOnUiThread {
                val e = JSONObject(json)
                val pct = e.optInt("pct")
                when (e.optString("estado")) {
                    "permiso" -> txt.text = "Android pide permiso: activa \"Permitir de esta fuente\" para JAT Cámara, vuelve y toca Actualizar otra vez."
                    "descargando" -> { barra.progress = pct; txt.text = "Descargando… $pct %" }
                    "instalando" -> { barra.progress = 100; txt.text = "Abriendo el instalador…"; d.dismiss() }
                    "error" -> txt.text = "No se pudo descargar. Revisa el internet e intenta de nuevo."
                }
            }
        }
    }
}

class AjustesActivity : Pantalla() {

    override val pestana = 3

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(20))
        }

        val rafaga = seccion(caja, "Ráfaga")
        nota(rafaga, "Máximo de fotos al mantener apretado el botón:")
        opciones(rafaga, listOf(10, 20, 30, 50), Ajustes.limiteRafaga(this)) { Ajustes.setLimiteRafaga(this, it) }

        val noche = seccion(caja, "🌙 Modo noche")
        nota(noche, "Fotos que junta. Más fotos = menos granitos, pero hay que sostener quieto más tiempo.")
        opciones(noche, listOf(4, 6, 8), Ajustes.fotosNoche(this)) { Ajustes.setFotosNoche(this, it) }

        val camara = seccion(caja, "Cámara")
        interruptor(camara, "Sonido al tomar la foto", Ajustes.sonido(this)) { Ajustes.setSonido(this, it) }
        interruptor(camara, "Rejilla para encuadrar", Ajustes.cuadricula(this)) { Ajustes.setCuadricula(this, it) }

        val act = seccion(caja, "Actualizaciones")
        act.addView(texto("JAT Cámara  v" + versionApp(), 19f, TEXTO, true).apply { setPadding(0, 0, 0, dp(6)) })
        interruptor(act, "Buscar versión nueva al abrir", Ajustes.autoActualizar(this)) { Ajustes.setAutoActualizar(this, it) }
        val estado = texto("", 16f, GRIS)
        act.addView(boton("Buscar actualización ahora", true) {
            ActualizarUI.revisar(this, silencioso = false) { estado.text = it }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        act.addView(estado.apply { setPadding(0, dp(8), 0, 0) })

        val resp = seccion(caja, "Respaldo")
        nota(resp, "Fotos: galería, carpeta Imágenes/JATCamara.\nEscaneos: Imágenes/JATCamara/Escaneos y Descargas/JATCamara (PDF).\nNo se borran si desinstalas la app o borras sus datos.")

        caja.addView(firma(), LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(18); bottomMargin = dp(10)
        })
        armar("Ajustes", ScrollView(this).apply { addView(caja) })
    }

    private fun seccion(caja: LinearLayout, t: String): LinearLayout {
        val c = tarjeta()
        c.addView(texto(t, 20f, TEXTO, true).apply { setPadding(0, 0, 0, dp(8)) })
        caja.addView(c, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        return c
    }

    private fun nota(caja: LinearLayout, t: String) =
        caja.addView(texto(t, 16f, GRIS).apply { setPadding(0, 0, 0, dp(10)) })

    private fun opciones(caja: LinearLayout, valores: List<Int>, actual: Int, elegir: (Int) -> Unit) {
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val botones = ArrayList<TextView>()
        for (v in valores) {
            val b = chip("$v") {}
            b.setOnClickListener { elegir(v); botones.forEachIndexed { i, x -> pintarChip(x, valores[i] == v) } }
            pintarChip(b, v == actual)
            botones.add(b)
            fila.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        }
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
