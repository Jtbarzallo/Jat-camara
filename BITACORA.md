# Bitácora — Cámara JAT

> 📌 **Regla fija de Jorge (24 dic 2026), para todas las aplicaciones:** estar siempre a la vanguardia.
> En cada cambio: hacer lluvia de ideas, buscar mejoras en cualquier aspecto (no solo las que pide Jorge), avisarle y proponerle innovaciones. Lo propuesto se anota en la lista de mejoras y lo hecho, aquí.

## 2026-12-03 · v1.0
- Jorge preguntó por apps de iPhone que mejoran la foto y pidió una propia para su Redmi Note 11, con función de ráfaga y con actualizaciones como sus otras apps. Repositorio: Jat-camara.
- App nativa Android (Kotlin + CameraX). Misma llave jat.keystore y mismo sistema de actualización que JAT Drive (Releases de GitHub).
- Ráfaga: mantener apretado; pide 2 fotos a la vez para ir más rápido; se detiene al soltar o al llegar al límite. Límite honesto: una app de terceros saca menos fotos por segundo que la cámara de Xiaomi.
- Nitidez: se mide con la varianza del Laplaciano en una copia pequeña; la más alta = ⭐.
- Modo noche: fotos a la mitad de resolución, alineadas con la primera y promediadas; luego niveles automáticos. Hay que sostener quieto.
- Regla de respaldo aplicada: las fotos van a Imágenes/JATCamara (galería pública, no se borran al desinstalar). Los ajustes son solo preferencias (Android los respalda con la copia de seguridad del sistema). Errores en errores.txt.

## 2026-12-03 · v1.1 — Escáner y estilo del Reproductor
- Jorge pidió una cámara de escaneo (bordes, perspectiva, PDF/imagen, alto contraste). Recomendé ponerlo dentro de Cámara JAT; aceptó.
- Escáner: ML Kit Document Scanner 16.0.0 (Google Play services; la primera vez descarga el módulo). Pide solo JPEG; la app aplica su modo y arma el PDF (PdfDocument, A4), página por página para no llenar la memoria.
- Alto contraste: se estima la luz del papel por zonas (máximo local + promedio) y se divide; así se quitan sombras. B/N = umbral 80 % del papel.
- Interfaz: Jorge pidió que se parezca al Reproductor JAT y eligió "todo claro" y barra Cámara · Escanear · Fotos · Ajustes. Colores copiados del reproductor (#FBFBFC, #1E3A8A, #DCE4F4, chips #E6E8ED).
- Regla de respaldo: escaneos en Imágenes/JATCamara/Escaneos (imagen) y Descargas/JATCamara (PDF); no se borran al desinstalar.

## 2026-12-03 · v1.2 — Caricaturas
- Jorge preguntó si se pueden convertir fotos en caricaturas; se le mostraron ejemplos y pidió aplicar "Dibujo" e "IA" a la app.
- Dibujo: bilateral 5x5 ×3 a media resolución, escalones de luz (9) conservando el color, saturación +15 %, bordes = más oscuro que el promedio 9x9 menos 8, limpieza 2x2. Probado antes en PC con fotos de prueba.
- IA: modelo whitebox_cartoon_gan_dr.tflite (entrada 512x512, valores -1..1) tomado del tutorial CartoonGAN-e2e-tflite (Apache 2.0); los pesos vienen de White-box Cartoonization, que pide uso NO comercial → solo uso personal. Se procesa por pedazos con mezcla suave (sin costuras, verificado en PC).
- Respaldo: las caricaturas se guardan como copia en Imágenes/JATCamara (no se borran al desinstalar).

## 2026-12-04
- Jorge vio el estilo de caricatura animada (FrameArto). Se le explicó que requiere IA generativa por internet (Gemini, ~$0,039 por imagen, plan pagado). Decidió no usarlo; no se integra.

## 2026-12-04 · v1.3 — Escaneo más nítido con brillo
- Jorge probó escanear un papel y en los bordes, por el brillo, se perdía la nitidez de las letras. Pidió investigar a fondo.
- Causa encontrada en la app: el modo B/N usaba un corte fijo (80 % de la luz del papel); con reflejo las letras quedan gris clarito y se borraban. Si el reflejo deja la zona totalmente blanca, ningún programa la recupera (solo combinando varias fotos, como PhotoScan de Google).
- Nuevo método (idea de Sauvola/Bernsen): 1) quitar la luz desigual del papel; 2) en zonas de ~1/25 de la hoja medir tinta (mínimo) y papel (máximo); 3) es tinta si la zona tiene contraste (>12 %), el punto es más oscuro que el papel (>7 %) y está bajo el 55 % del rango local; 4) limpieza 2x2. Alto contraste: grises suaves solo junto a las letras. Parámetros elegidos probando en PC (120/70; 150/80 ya perdía letras).
- Resolución 3200 px y JPEG 95 %, con reintento a 2400 si falta memoria.
- Aviso de brillo: si ≥2 % de la hoja son bloques de 16 px casi blancos puros (≥250), se muestra el aviso con consejos (flash apagado, luz de costado, inclinar).
- Jorge aprobó los puntos 1–3 y pidió no olvidar nunca la bitácora de cada mejora en todos los programas.
- Respaldo: sin cambios (escaneos en Imágenes/JATCamara/Escaneos y Descargas/JATCamara).

## 2026-12-04 · v1.4 — Ícono y nombre
- Jorge mandó la imagen de un ícono que le gusta (fondo verde azulado, lente plateado) y pidió cambiar el ícono; pidió que le avise antes de empezar si tengo más ideas.
- Se le mostraron 3 opciones (A igual a su idea, B con ola JanOceans, C azul del reproductor) y 3 ideas extra. Eligió B, el punto 1 (nombre "JAT Cámara") y el punto 3 (ícono del acceso directo). No eligió el ícono temático.
- Se dibujó desde cero (no se copió la imagen): vector adaptativo con degradados (fondo #159098→#0E6A70, aro plateado, vidrio azul radial, ola #7FE0BE). Vista previa revisada en PC antes de subir.
- Respaldo: sin cambios.

## 20 dic 2026 — 🔴 Ícono nuevo: sello de cera
- Ícono cambiado al sello de cera de JAT (dibujado por código, liviano): cera gruesa con relieve, brillo y burbujas; símbolo de la app en metal cromado. Colores por tipo: rojo = música, verde oscuro = estudio, azul = trabajo, negro = herramientas.
- Archivos: res/drawable/jat_sello_bg.xml, jat_sello_fg.xml, mipmap-anydpi-v26/jat_sello.xml y PNG por densidad (si es Android); .ico / favicon / sello.png según el programa. Los íconos viejos quedan sin usar.
