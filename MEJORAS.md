# Lista de mejoras — Cámara JAT

## Hechas (v1.0 — 2026-12-03)
- [x] App Android (APK) que se compila sola en GitHub y se publica en Releases, firmada con jat.keystore.
- [x] Actualizaciones: busca versión nueva al abrir (se puede apagar), botón "Buscar actualización ahora", ventana con novedades y barra de descarga.
- [x] Foto normal con un toque; sonido de obturador (se puede apagar).
- [x] Ráfaga manteniendo apretado: contador grande, límite elegible (10/20/30/50), muestra fotos por segundo al terminar.
- [x] Revisión de ráfaga: ⭐ la más nítida, "Quedarme solo con la mejor", marcar y borrar.
- [x] Modo noche: junta 4/6/8 fotos alineadas (búsqueda gruesa + fina) y aclara automáticamente.
- [x] Mejorar: brillo, contraste, color, nitidez, Automático; guarda copia aparte.
- [x] Flash, temporizador, rejilla, luz (exposición), zoom con dos dedos, tocar para enfocar, cámara frontal.
- [x] Fotos derechas aunque el celular esté de lado.
- [x] Galería propia (Imágenes/JATCamara), visor con deslizar, enviar y borrar.
- [x] Letra grande y botones grandes; firma JanOceans en Ajustes.
- [x] Respaldo: fotos en la galería pública (sobreviven si se desinstala la app); registro de errores en archivo.

## Hechas (v1.1 — 2026-12-03)
- [x] Escáner de documentos (ML Kit de Google): detecta bordes, endereza la hoja, varias páginas, importar de galería.
- [x] Modos de escaneo: Original, Blanco y negro (imprimir) y Alto contraste (leer); quita sombras del papel.
- [x] Formato: PDF, imagen o los dos. PDF tamaño A4 armado por la app.
- [x] Visor de PDF dentro de la app, enviar y borrar.
- [x] Acceso directo "Escanear" al mantener apretado el ícono.
- [x] Interfaz clara igual al Reproductor JAT: título grande, chips redondeados, azul marino, lista con miniaturas, barra de abajo (Cámara · Escanear · Fotos · Ajustes).
- [x] Fotos con filtros (Todas, Fotos, Ráfagas, Noche, Mejoradas, Escaneos); cada ráfaga es una sola fila.
- [x] Firma JanOceans igual a la del Reproductor (tarjeta blanca con olas).

## Hechas (v1.2 — 2026-12-03)
- [x] 🎨 Caricatura en el visor: "Dibujo" (filtro cómic: colores planos + bordes negros, sin internet) y "Con IA" (modelo White-box Cartoonization en TensorFlow Lite, sin internet, por pedazos de 512 px sin costuras).
- [x] Guarda copia JAT_CARICATURA_ (la original no se toca); filtro "🎨 Caricaturas" en Fotos.
- [x] Visor con botones en dos filas (Mejorar · Caricatura / Enviar · Borrar).

## Hechas (v1.3 — 2026-12-04)
- [x] Escaneo con brillo: nuevo método de Blanco y negro y Alto contraste que decide con el contraste de cada zona (letras gris clarito por el reflejo vuelven a salir negras). Probado en PC con brillo simulado.
- [x] Escaneos a más resolución: 3200 px (antes 2400), JPEG 95 %; si falta memoria baja a 2400.
- [x] Aviso "⚠️ Hay brillo en la página N" con consejos y botón "Escanear otra vez".

## Hechas (v1.4 — 2026-12-04)
- [x] Ícono nuevo (opción B elegida por Jorge): fondo verde azulado, lente plateado con vidrio azul y reflejos, punto de flash y ola JanOceans verde. Dibujado desde cero (vector adaptativo).
- [x] Nombre de la app: "JAT Cámara" (antes "Cámara JAT"), también en títulos y ventanas.
- [x] Ícono del acceso directo "Escanear" con el mismo estilo (círculo verde azulado y hoja plateada).

## Pendientes / ideas
- [ ] Probar en el Redmi Note 11 real: velocidad de ráfaga y calidad del modo noche.
- [ ] Opción "calidad máxima" para foto normal (hoy usa el modo rápido para que la ráfaga vuele).
- [ ] Modo noche a resolución completa (hoy trabaja a la mitad para no quedarse sin memoria).
- [ ] Vídeo.
- [ ] Hacer GIF o vídeo cortito con las fotos de una ráfaga.
- [ ] Escaneo: convertir letra a texto (OCR) para copiar o leer en voz alta.
- [ ] Probar en el celular real el escáner y los modos de alto contraste.
- [ ] Escaneo sin reflejos con varias fotos combinadas (como Google PhotoScan): cámara de escaneo propia; solo si el aviso de brillo sale seguido.
- [ ] Ícono para "Íconos temáticos" (un solo color): propuesto, Jorge no lo eligió por ahora.
- [ ] Probar en el celular real la velocidad de la caricatura con IA (en PC tarda ~0,3 s por pedazo; una foto usa ~6 pedazos).
- [ ] Caricatura exagerada (cabeza grande): necesitaría servicio pagado en internet; no hecho.
- Descartado (dic 2026): caricatura estilo dibujo animado con Gemini (pago ~$0,039 por foto). Jorge decidió no usarlo.

## En fila (aprobado por Jorge, 24 dic 2026; va después de Inglés JAT)
- [ ] 🧾 El escáner lee el texto de una factura o documento y permite copiarlo, sin internet.
