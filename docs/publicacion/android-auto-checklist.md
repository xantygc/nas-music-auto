# Requisitos de calidad de Android Auto para apps multimedia

Fuente: [Car app quality](https://developer.android.com/docs/quality-guidelines/car-app-quality), nivel «Car ready» (obligatorio para pruebas abiertas y producción). Estado según lo que sé; **ninguno está verificado en un coche o DHU**.

| ID | Requisito | Estado |
|---|---|---|
| MA-1 | No reproducir al arrancar sin acción del usuario | Debería cumplirse: solo se reproduce al elegir algo |
| MC-1 | MediaSession con play/pausa y título y carátula de cada elemento | Implementado; las carátulas son URLs del NAS con sesión: **verificar que se ven** |
| VC-1 | Soportar comandos de voz (Asistente/Gemini) | Búsqueda y «reproduce X» implementados; **sin probar** |
| DR-1/2/3 | Botones <2 s, arranque <10 s, carga de contenido <10 s | **Riesgo**: QuickConnect por relé puede ser lento; medir con DHU |
| EP-2 | Restaurar el estado al relanzar | **No implementado** (no recuerda la cola) |
| VD-2/VD-3 | Iconos blancos y colores optimizables | Pendiente: los iconos de las pestañas raíz no tienen iconos propios |
| IU-1, ST-1, SA-1 | Sin imágenes extra, texto en movimiento ni animaciones | Cumple (solo carátulas de contexto) |
| AD-1, NA-1, IN-1 | Sin anuncios ni notificaciones irrelevantes | Cumple |
| VI-1 | Si hay que mirar el móvil, avisar de hacerlo solo si es seguro | Falta: si no hay sesión, el coche muestra «abre la app en el móvil» |

Cómo probar: Android Auto Desktop Head Unit, siguiendo [Test using the DHU](https://developer.android.com/training/cars/testing/dhu).
