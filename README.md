# KAI-Audio — Historial acumulativo

## BASE original recibida el 2026-11-07
- Archivo de origen: `KAI-Audio(7).zip` (BASE congelada, no modificada).
- Contenido: `KAIAudioFormatSpec.java`, `KAIAudioPlayback.java`, `KAIAudioRecorder.java` y `KAIWavStreamWriter.java`.
- La BASE no incluía `src/README.md`, clase de versión ni un número de versión global. La única versión explícita en sus fuentes era `V6.32.0` en `KAIAudioFormatSpec.java`; se toma como referencia para continuar con `v6.32.1`. No se reconstruyen ni inventan entradas históricas ausentes.

## v6.32.1 — 2026-11-07
**Alcance:** aislamiento de sesiones y seguridad de recursos en grabación y reproducción, sin cambios en API pública ni en conversión PCM/WAV.

### `src/cl/mc3d/kai/audio/KAIAudioPlayback.java`
- Cada reproducción tiene su propio contexto (hilo, cancelación y línea JavaSound).
- `stop()` detiene únicamente los recursos de la sesión a la que se aplica.
- Al terminar, una sesión antigua solo limpia el estado global si sigue siendo la sesión vigente.
- Una reproducción sustituida no emite `onStopped()` global tardío para evitar reiniciar el estado visual de su sucesora.
- Se evita reactivar una sesión cancelada durante la adquisición/apertura de la línea.

### `src/cl/mc3d/kai/audio/KAIAudioRecorder.java`
- Cada captura mantiene su propia cancelación, línea y propiedad del hilo.
- No se permite iniciar otra captura hasta finalizar el cierre de la línea, el cierre de WAV y las notificaciones de la sesión precedente; se evita escritura/truncado concurrente del mismo destino por este objeto.
- `isRecording()` permanece verdadero mientras la captura aún pertenece al objeto, incluyendo el cierre posterior a `stop()`; se libera al completar la finalización.
- Una sesión cancelada en preparación no continúa abriendo dispositivos innecesariamente.
- Si la grabación falla antes de crear su escritor WAV, no se borra un archivo preexistente en la ruta de salida.
- El estado de captura se libera incluso si `onStopped()` lanza una excepción.

### Compatibilidad y verificación
- Sin cambios en `KAIAudioFormatSpec.java` ni `KAIWavStreamWriter.java` respecto de la BASE.
- Conservadas las firmas públicas de `start`, `stop`, `play`, `isRecording`, `isPlaying` y de los listeners.
- Compilación `javac --release 8` y OpenJDK 21: correcta.
- Pruebas sintéticas sin dispositivo físico: sustitución de reproducciones con hilos superpuestos, cierre exclusivo de línea, rechazo de grabación concurrente durante finalización, protección de archivo preexistente y creación de WAV PCM16: correctas.
- Pendiente de certificación física: JavaSound/PhoenixMixerProvider con micrófono y salida reales en cada plataforma.
