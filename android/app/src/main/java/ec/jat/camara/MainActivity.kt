package ec.jat.camara

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.media.MediaActionSound
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Rejilla de 3x3 sobre la zona de la foto (4:3). */
class Rejilla(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFFFFF.toInt(); strokeWidth = c.dp(1).toFloat() }
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val alto = minOf(height.toFloat(), w * 4f / 3f)
        val arriba = (height - alto) / 2f
        for (i in 1..2) {
            val x = w * i / 3f; canvas.drawLine(x, arriba, x, arriba + alto, p)
            val y = arriba + alto * i / 3f; canvas.drawLine(0f, y, w, y, p)
        }
    }
}

class MainActivity : ComponentActivity() {

    private lateinit var vista: PreviewView
    private lateinit var rejilla: Rejilla
    private lateinit var aviso: TextView
    private lateinit var enfoque: View
    private lateinit var obturador: View
    private lateinit var miniatura: ImageView
    private lateinit var btnFlash: TextView
    private lateinit var btnTimer: TextView
    private lateinit var btnRejilla: TextView
    private lateinit var btnLuz: TextView
    private lateinit var filaLuz: LinearLayout
    private lateinit var barraLuz: SeekBar
    private lateinit var txtLuz: TextView
    private lateinit var txtFoto: TextView
    private lateinit var txtNoche: TextView
    private lateinit var ayuda: TextView

    private var camara: Camera? = null
    private var captura: ImageCapture? = null
    private var trasera = true
    private var flash = ImageCapture.FLASH_MODE_OFF
    private var temporizador = 0
    private var modoNoche = false
    private var ocupado = false

    // Ráfaga
    private var enRafaga = false
    private var rafagaActiva = false
    private var rafagaArrancada = false
    private var rafagaId = ""
    private var pedidas = 0
    private var enVuelo = 0
    private var guardadas = 0
    private var errores = 0
    private var inicioRafaga = 0L

    private val manejador = Handler(Looper.getMainLooper())
    private val trabajo = Executors.newSingleThreadExecutor()
    private val sonido = MediaActionSound()
    private lateinit var orientacion: OrientationEventListener

    private val pedirPermiso = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) iniciarCamara() else mostrarAviso("Sin permiso de cámara", 3000)
    }

    private val arrancarRafaga = Runnable {
        rafagaArrancada = true
        iniciarRafaga()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        sonido.load(MediaActionSound.SHUTTER_CLICK)
        construir()

        orientacion = object : OrientationEventListener(this) {
            override fun onOrientationChanged(o: Int) {
                if (o == ORIENTATION_UNKNOWN) return
                val r = when (o) {
                    in 45 until 135 -> Surface.ROTATION_270
                    in 135 until 225 -> Surface.ROTATION_180
                    in 225 until 315 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
                captura?.targetRotation = r
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            iniciarCamara()
        } else {
            pedirPermiso.launch(Manifest.permission.CAMERA)
        }

        if (savedInstanceState == null && Ajustes.autoActualizar(this)) {
            ActualizarUI.revisar(this, silencioso = true)
        }
    }

    override fun onResume() {
        super.onResume()
        if (orientacion.canDetectOrientation()) orientacion.enable()
        rejilla.visibility = if (Ajustes.cuadricula(this)) View.VISIBLE else View.GONE
        btnRejilla.text = "▦\n" + if (Ajustes.cuadricula(this)) "Sí" else "No"
        ayuda.text = textoAyuda()
        cargarMiniatura()
    }

    override fun onPause() {
        super.onPause()
        orientacion.disable()
        if (rafagaArrancada) { manejador.removeCallbacks(arrancarRafaga); detenerRafaga() }
    }

    override fun onDestroy() {
        super.onDestroy()
        sonido.release()
        trabajo.shutdown()
    }

    // ---------------------------------------------------------------- pantalla

    private fun circulo(color: Int, borde: Int = 0, colorBorde: Int = 0) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL; setColor(color)
        if (borde > 0) setStroke(borde, colorBorde)
    }

    private fun botonArriba(t: String, accion: () -> Unit) = texto(t, 15f, TEXTO, true).apply {
        gravity = Gravity.CENTER
        setPadding(0, dp(6), 0, dp(6))
        setOnClickListener { accion() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun construir() {
        val raiz = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        vista = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
        raiz.addView(vista, FrameLayout.LayoutParams(-1, -1))

        rejilla = Rejilla(this)
        raiz.addView(rejilla, FrameLayout.LayoutParams(-1, -1))

        enfoque = View(this).apply {
            background = circulo(Color.TRANSPARENT, dp(3), 0xFFFFD60A.toInt()); visibility = View.GONE
        }
        raiz.addView(enfoque, FrameLayout.LayoutParams(dp(76), dp(76)))

        aviso = texto("", 44f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setShadowLayer(12f, 0f, 0f, Color.BLACK)
            visibility = View.GONE
        }
        raiz.addView(aviso, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))

        // Barra de arriba
        val arriba = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0x99000000.toInt())
            setPadding(dp(4), dp(30), dp(4), dp(4))
        }
        btnFlash = botonArriba("⚡\nNo") { cambiarFlash() }
        btnTimer = botonArriba("⏱\nNo") { cambiarTemporizador() }
        btnRejilla = botonArriba("▦\nNo") {
            val v = !Ajustes.cuadricula(this); Ajustes.setCuadricula(this, v)
            rejilla.visibility = if (v) View.VISIBLE else View.GONE
            btnRejilla.text = "▦\n" + if (v) "Sí" else "No"
        }
        btnLuz = botonArriba("☀\nLuz") {
            filaLuz.visibility = if (filaLuz.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        val btnAjustes = botonArriba("⚙\nAjustes") { startActivity(Intent(this, AjustesActivity::class.java)) }
        for (b in listOf(btnFlash, btnTimer, btnRejilla, btnLuz, btnAjustes)) {
            arriba.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        raiz.addView(arriba, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        // Zona de abajo
        val abajo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0x99000000.toInt())
            setPadding(dp(12), dp(8), dp(12), dp(18))
        }

        filaLuz = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE
        }
        barraLuz = SeekBar(this)
        txtLuz = texto("0", 18f, TEXTO, true)
        filaLuz.addView(texto("☀ Luz", 18f, TEXTO, true))
        filaLuz.addView(barraLuz, LinearLayout.LayoutParams(0, dp(48), 1f))
        filaLuz.addView(txtLuz, LinearLayout.LayoutParams(dp(56), -2))
        abajo.addView(filaLuz)

        val modos = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        txtFoto = texto("FOTO", 20f, VERDE, true).apply { setPadding(dp(22), dp(8), dp(22), dp(8)); setOnClickListener { ponerModo(false) } }
        txtNoche = texto("🌙 NOCHE", 20f, GRIS, true).apply { setPadding(dp(22), dp(8), dp(22), dp(8)); setOnClickListener { ponerModo(true) } }
        modos.addView(txtFoto); modos.addView(txtNoche)
        abajo.addView(modos)

        val controles = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        miniatura = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = fondoRedondo(PANEL, dp(12).toFloat(), dp(2), Color.WHITE)
            clipToOutline = true
            setOnClickListener { startActivity(Intent(this@MainActivity, GaleriaActivity::class.java)) }
        }
        obturador = View(this).apply { background = circulo(Color.WHITE, dp(6), 0xFFBBBBBB.toInt()) }
        val girar = texto("🔄", 30f).apply {
            gravity = Gravity.CENTER
            background = circulo(PANEL)
            setOnClickListener { if (!ocupado) { trasera = !trasera; iniciarCamara() } }
        }
        controles.addView(miniatura, LinearLayout.LayoutParams(dp(68), dp(68)))
        controles.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        controles.addView(obturador, LinearLayout.LayoutParams(dp(92), dp(92)))
        controles.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        controles.addView(girar, LinearLayout.LayoutParams(dp(68), dp(68)))
        abajo.addView(controles)

        ayuda = texto("", 16f, GRIS).apply { gravity = Gravity.CENTER }
        abajo.addView(ayuda)
        raiz.addView(abajo, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        setContentView(raiz)

        // Obturador: tocar = foto; mantener = ráfaga
        obturador.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    rafagaArrancada = false
                    v.scaleX = 0.9f; v.scaleY = 0.9f
                    if (!modoNoche && temporizador == 0 && !ocupado) manejador.postDelayed(arrancarRafaga, 450)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.scaleX = 1f; v.scaleY = 1f
                    manejador.removeCallbacks(arrancarRafaga)
                    if (rafagaArrancada) detenerRafaga()
                    else if (e.actionMasked == MotionEvent.ACTION_UP) disparar()
                }
            }
            true
        }

        // Pellizcar = zoom; tocar = enfocar
        val escala = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val c = camara ?: return false
                val z = c.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                val nuevo = z * d.scaleFactor
                c.cameraControl.setZoomRatio(nuevo)
                val max = c.cameraInfo.zoomState.value?.maxZoomRatio ?: nuevo
                mostrarAviso(String.format(Locale.US, "%.1fx", nuevo.coerceIn(1f, max)), 700)
                return true
            }
        })
        vista.setOnTouchListener { v, e ->
            escala.onTouchEvent(e)
            if (e.actionMasked == MotionEvent.ACTION_UP && !escala.isInProgress && e.eventTime - e.downTime < 300) {
                enfocar(e.x, e.y); v.performClick()
            }
            true
        }

        barraLuz.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, deUsuario: Boolean) {
                val c = camara ?: return
                val rango = c.cameraInfo.exposureState.exposureCompensationRange
                val indice = rango.lower + p
                if (deUsuario) c.cameraControl.setExposureCompensationIndex(indice)
                val paso = c.cameraInfo.exposureState.exposureCompensationStep.toFloat()
                txtLuz.text = String.format(Locale.US, "%+.1f", indice * paso)
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
    }

    private fun textoAyuda() =
        if (modoNoche) "Modo noche: sostén el celular quieto ${Ajustes.fotosNoche(this)} fotos"
        else "Toca: foto  ·  Mantén: ráfaga (hasta ${Ajustes.limiteRafaga(this)})"

    private fun ponerModo(noche: Boolean) {
        if (ocupado) return
        modoNoche = noche
        txtFoto.setTextColor(if (noche) GRIS else VERDE)
        txtNoche.setTextColor(if (noche) VERDE else GRIS)
        ayuda.text = textoAyuda()
        captura?.flashMode = if (noche) ImageCapture.FLASH_MODE_OFF else flash
    }

    private fun cambiarFlash() {
        flash = when (flash) {
            ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
            else -> ImageCapture.FLASH_MODE_OFF
        }
        btnFlash.text = "⚡\n" + when (flash) {
            ImageCapture.FLASH_MODE_AUTO -> "Auto"; ImageCapture.FLASH_MODE_ON -> "Sí"; else -> "No"
        }
        if (!modoNoche) captura?.flashMode = flash
    }

    private fun cambiarTemporizador() {
        temporizador = when (temporizador) { 0 -> 3; 3 -> 10; else -> 0 }
        btnTimer.text = "⏱\n" + if (temporizador == 0) "No" else "${temporizador}s"
    }

    private val ocultar = Runnable { aviso.visibility = View.GONE }

    private fun mostrarAviso(t: String, ms: Long = 0) {
        manejador.removeCallbacks(ocultar)
        aviso.text = t
        aviso.visibility = View.VISIBLE
        if (ms > 0) manejador.postDelayed(ocultar, ms)
    }

    private fun enfocar(x: Float, y: Float) {
        val c = camara ?: return
        val punto = vista.meteringPointFactory.createPoint(x, y)
        c.cameraControl.startFocusAndMetering(
            FocusMeteringAction.Builder(punto).setAutoCancelDuration(4, TimeUnit.SECONDS).build()
        )
        enfoque.translationX = x - dp(38); enfoque.translationY = y - dp(38)
        enfoque.visibility = View.VISIBLE
        enfoque.alpha = 1f
        enfoque.animate().alpha(0f).setStartDelay(900).setDuration(400).withEndAction { enfoque.visibility = View.GONE }.start()
    }

    private fun cargarMiniatura() {
        Thread {
            val f = Fotos.listar(this).firstOrNull()
            val bmp = f?.let {
                try { contentResolver.loadThumbnail(it.uri, Size(200, 200), null) } catch (_: Exception) { null }
            }
            runOnUiThread { miniatura.setImageBitmap(bmp) }
        }.start()
    }

    private fun ponerMiniatura(uri: Uri) {
        Thread {
            val bmp = try { contentResolver.loadThumbnail(uri, Size(200, 200), null) } catch (_: Exception) { null }
            if (bmp != null) runOnUiThread { miniatura.setImageBitmap(bmp) }
        }.start()
    }

    private fun hora() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private fun destello() {
        vista.alpha = 0.2f
        vista.animate().alpha(1f).setDuration(180).start()
    }

    // ---------------------------------------------------------------- cámara

    private fun iniciarCamara() {
        val futuro = ProcessCameraProvider.getInstance(this)
        futuro.addListener({
            try {
                val p = futuro.get()
                val formato = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .build()
                val previa = Preview.Builder().setResolutionSelector(formato).build()
                previa.setSurfaceProvider(vista.surfaceProvider)

                val formatoFoto = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                    .build()
                val cap = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setResolutionSelector(formatoFoto)
                    .setJpegQuality(95)
                    .setFlashMode(if (modoNoche) ImageCapture.FLASH_MODE_OFF else flash)
                    .build()

                val selector = if (trasera) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                p.unbindAll()
                camara = p.bindToLifecycle(this, selector, previa, cap)
                captura = cap
                prepararLuz()
            } catch (e: Exception) {
                mostrarAviso("No se pudo abrir la cámara", 3000)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun prepararLuz() {
        val c = camara ?: return
        val estado = c.cameraInfo.exposureState
        if (!estado.isExposureCompensationSupported) {
            btnLuz.visibility = View.INVISIBLE; filaLuz.visibility = View.GONE; return
        }
        btnLuz.visibility = View.VISIBLE
        val r = estado.exposureCompensationRange
        barraLuz.max = r.upper - r.lower
        barraLuz.progress = estado.exposureCompensationIndex - r.lower
    }

    private fun disparar() {
        if (ocupado || captura == null) return
        if (temporizador > 0) cuentaRegresiva(temporizador) else tomar()
    }

    private fun cuentaRegresiva(n: Int) {
        ocupado = true
        if (n == 0) { aviso.visibility = View.GONE; ocupado = false; tomar(); return }
        mostrarAviso("$n")
        obturador.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        manejador.postDelayed({ cuentaRegresiva(n - 1) }, 1000)
    }

    private fun tomar() = if (modoNoche) fotoNocturna() else fotoSimple()

    private fun fotoSimple() {
        val cap = captura ?: return
        ocupado = true
        destello()
        if (Ajustes.sonido(this)) sonido.play(MediaActionSound.SHUTTER_CLICK)
        cap.takePicture(Fotos.opcionesSalida(this, "JAT_${hora()}"), ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                    ocupado = false
                    r.savedUri?.let { ponerMiniatura(it) }
                }
                override fun onError(e: ImageCaptureException) {
                    ocupado = false
                    mostrarAviso("No se pudo tomar la foto", 2000)
                }
            })
    }

    // ---------------------------------------------------------------- ráfaga

    private fun iniciarRafaga() {
        val cap = captura ?: return
        if (ocupado) return
        ocupado = true; enRafaga = true; rafagaActiva = true
        rafagaId = hora(); pedidas = 0; enVuelo = 0; guardadas = 0; errores = 0
        inicioRafaga = SystemClock.elapsedRealtime()
        cap.flashMode = ImageCapture.FLASH_MODE_OFF
        obturador.background = circulo(0xFFFF3B30.toInt(), dp(6), Color.WHITE)
        obturador.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        mostrarAviso("RÁFAGA\n0")
        pedirSiguiente(); pedirSiguiente()
    }

    private fun pedirSiguiente() {
        val cap = captura
        val limite = Ajustes.limiteRafaga(this)
        if (enRafaga && pedidas >= limite) enRafaga = false
        if (!enRafaga || cap == null) {
            if (enVuelo == 0) terminarRafaga()
            return
        }
        pedidas++; enVuelo++
        val nombre = String.format(Locale.US, "JAT_RAFAGA_%s_%03d", rafagaId, pedidas)
        if (Ajustes.sonido(this)) sonido.play(MediaActionSound.SHUTTER_CLICK)
        cap.takePicture(Fotos.opcionesSalida(this, nombre), ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                    enVuelo--; guardadas++
                    if (rafagaActiva) mostrarAviso("RÁFAGA\n$guardadas")
                    r.savedUri?.let { ponerMiniatura(it) }
                    pedirSiguiente()
                }
                override fun onError(e: ImageCaptureException) {
                    enVuelo--; errores++
                    if (errores > 5) enRafaga = false
                    pedirSiguiente()
                }
            })
    }

    private fun detenerRafaga() {
        enRafaga = false
        if (enVuelo == 0) terminarRafaga()
    }

    private fun terminarRafaga() {
        if (!rafagaActiva) return
        rafagaActiva = false
        captura?.flashMode = flash
        obturador.background = circulo(Color.WHITE, dp(6), 0xFFBBBBBB.toInt())
        val seg = (SystemClock.elapsedRealtime() - inicioRafaga) / 1000.0
        val porSeg = if (seg > 0) guardadas / seg else 0.0
        ocupado = false
        if (guardadas == 0) { mostrarAviso("No se guardaron fotos", 2000); return }
        mostrarAviso(String.format(Locale.US, "%d fotos\n%.1f por segundo", guardadas, porSeg), 1500)
        val prefijo = "JAT_RAFAGA_${rafagaId}_"
        manejador.postDelayed({
            startActivity(Intent(this, GaleriaActivity::class.java).putExtra("rafaga", prefijo))
        }, 900)
    }

    // ---------------------------------------------------------------- modo noche

    private fun fotoNocturna() {
        val cap = captura ?: return
        ocupado = true
        val total = Ajustes.fotosNoche(this)
        val apilador = Apilador()
        var tomadas = 0
        var giro = 0
        cap.flashMode = ImageCapture.FLASH_MODE_OFF
        mostrarAviso("🌙 Quieto…")
        if (Ajustes.sonido(this)) sonido.play(MediaActionSound.SHUTTER_CLICK)

        fun terminar() {
            trabajo.execute {
                var uri: Uri? = null
                try {
                    val res = apilador.resultado()
                    if (res != null) {
                        val derecha = Fotos.girar(res, giro)
                        uri = Fotos.guardarBitmap(this, derecha, "JAT_NOCHE_${hora()}")
                        derecha.recycle()
                    }
                } catch (_: OutOfMemoryError) {
                } catch (_: Exception) {}
                runOnUiThread {
                    ocupado = false
                    if (uri != null) { ponerMiniatura(uri!!); mostrarAviso("🌙 Lista", 1200) }
                    else mostrarAviso("No se pudo armar la foto", 2500)
                }
            }
        }

        fun siguiente() {
            cap.takePicture(ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(img: ImageProxy) {
                    giro = img.imageInfo.rotationDegrees
                    val buf = img.planes[0].buffer
                    val bytes = ByteArray(buf.remaining()); buf.get(bytes)
                    img.close()
                    tomadas++
                    mostrarAviso("🌙 Quieto…\n$tomadas / $total")
                    trabajo.execute {
                        try {
                            val op = BitmapFactory.Options().apply { inSampleSize = 2 }
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, op)
                            if (bmp != null) { apilador.agregar(bmp); bmp.recycle() }
                        } catch (_: OutOfMemoryError) {}
                    }
                    if (tomadas < total) siguiente()
                    else { mostrarAviso("🌙 Armando la foto…"); terminar() }
                }
                override fun onError(e: ImageCaptureException) {
                    if (tomadas > 0) { mostrarAviso("🌙 Armando la foto…"); terminar() }
                    else { ocupado = false; mostrarAviso("No se pudo tomar la foto", 2000) }
                }
            })
        }
        siguiente()
    }
}
