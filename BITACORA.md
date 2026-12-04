# Bitácora — Cámara JAT

## 2026-12-03 · v1.0
- Jorge preguntó por apps de iPhone que mejoran la foto y pidió una propia para su Redmi Note 11, con función de ráfaga y con actualizaciones como sus otras apps. Repositorio: Jat-camara.
- App nativa Android (Kotlin + CameraX). Misma llave jat.keystore y mismo sistema de actualización que JAT Drive (Releases de GitHub).
- Ráfaga: mantener apretado; pide 2 fotos a la vez para ir más rápido; se detiene al soltar o al llegar al límite. Límite honesto: una app de terceros saca menos fotos por segundo que la cámara de Xiaomi.
- Nitidez: se mide con la varianza del Laplaciano en una copia pequeña; la más alta = ⭐.
- Modo noche: fotos a la mitad de resolución, alineadas con la primera y promediadas; luego niveles automáticos. Hay que sostener quieto.
- Regla de respaldo aplicada: las fotos van a Imágenes/JATCamara (galería pública, no se borran al desinstalar). Los ajustes son solo preferencias (Android los respalda con la copia de seguridad del sistema). Errores en errores.txt.
