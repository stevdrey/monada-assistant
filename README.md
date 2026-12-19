# Monada Assistant

Muna es una mascota de escritorio para Linux que conversa en español, propone acciones y guía una práctica de registro de pedidos. La conversación usa [GPT-Live 1.2](https://developers.openai.com/api/docs/models/gpt-live-1.2). También podés probar los comandos por texto y por voz local.

![Muna en reposo](docs/pet.png)
![Panel de Monada](docs/muna.png)

## Arranque rápido

El MVP está orientado a Fedora Workstation con GNOME, PipeWire, Java 27 y Google Chrome estable. Usa aplicaciones nativas en /usr/bin. El Gradle Wrapper descarga JavaFX, Playwright y el resto de las dependencias en la primera compilación.

```bash
java -version
./monada
```

Hacé clic en Muna para abrir el panel o arrastrala para moverla. La ventana en reposo mide 108 × 99. El botón **×** o el menú contextual de la mascota permiten salir. Si una acción está pendiente, **Esc** la cancela. Durante una llamada sin confirmación pendiente, **Esc** finaliza la sesión. En reposo, **Esc** vuelve a mostrar solo la mascota.

### Conversación con GPT-Live 1.2

1. Conectá auriculares. Comprobá que PipeWire tenga micrófono y salida predeterminados y que estén instalados `pw-record` y `pw-play`.
2. Pulsá **GPT-Live 1.2**. Ingresá una clave de proyecto de OpenAI en el campo oculto o definí `OPENAI_API_KEY` antes de arrancar. La aplicación no guarda la clave en un archivo.
3. Revisá el aviso y pulsá **Conectar**. Esperá el indicador **Live** con el tiempo de sesión. El micrófono permanece activo durante la llamada.
4. Pedí «Muna, enseñame a registrar un pedido». Revisá la propuesta en pantalla. Solo **Confirmar** permite ejecutarla. Si elegís **Cancelar**, Muna devuelve la cancelación al modelo.
5. Usá **Finalizar sesión** para detener la captura y la reproducción. Cada sesión se limita a cinco minutos. Podés iniciar otra manualmente.

Se requiere acceso a `gpt-live-1.2` y a `gpt-6-luna` para la delegación de herramientas. El audio se envía a OpenAI. Los resultados aprobados pueden incluir datos del sistema y títulos de páginas. [La duración de la sesión y el uso del modelo delegado se cobran por separado](https://developers.openai.com/api/docs/pricing#live-session-duration). El temporizador limita el tiempo, sin establecer un presupuesto monetario. No se ha verificado una política de retención cero. Usá datos ficticios para la demo.

### Sin clave

Podés escribir un comando en cualquier momento en reposo. Para reconocimiento local en español, instalá también eSpeak NG, curl y unzip y ejecutá una vez lo siguiente desde la raíz del proyecto.

```bash
./voz-local.sh
```

El script verifica el SHA-256 del [modelo pequeño de Vosk en español](https://alphacephei.com/vosk/models) y lo descomprime en `.models/`, excluida de Git. Para usar otra ubicación, definí `MONADA_MODEL` con la ruta del directorio del modelo. Pulsá **Voz local**, esperá **Escuchando** y hablá. Una pausa, **Terminar** o el límite de 12 segundos cierran el turno. **Voz sí** silencia las respuestas locales al pulsarlo. Este modo reconoce un conjunto de comandos. Las búsquedas y el acceso a GitHub siguen requiriendo internet.

## Qué podés pedir

| Ejemplo | Efecto tras confirmar |
| --- | --- |
| «Espacio en disco», «memoria disponible», «sistema» | Ejecuta df, free o uname con argumentos fijos y resume la salida. |
| «Abrí la calculadora», «abrí mis archivos», «abrí el editor» | Solicita abrir Calculadora de GNOME, Nautilus o Editor de texto. |
| «Anotá comprar café para mañana» | Envía el texto por la entrada estándar a un documento nuevo del editor. El editor puede conservar borradores. |
| «Busca recetas de pan», «abrí el repositorio» | Abre Google o el proyecto en una ventana independiente de Chrome. |
| «Baja», «sube», «atrás», «lee el título» | Opera sobre la página gestionada por Muna. |
| «Iniciar tutorial», «revisa», «completa el pedido» | Abre, revisa o rellena el formulario local de demostración. |

Muna utiliza un perfil temporal de Chrome. No controla tus pestañas habituales. Al salir, cierra su ventana. La práctica usa un documento local en memoria sin servidor ni envío de pedidos. Completá un campo, decí «revisa» y observá dónde se coloca el foco. Probá con tres almuerzos en lugar de cuatro y después pedí «completa el pedido». Si editás un dato tras la revisión, desaparece la marca de verificación.

![Formulario de práctica verificado en Chrome](docs/pedido.png)

## Diseño y límites

- JavaFX mantiene la mascota, la vista previa y la decisión de cada acción. Los comandos escritos, reconocidos por Vosk o propuestos vía Live pasan por la misma lista de acciones. El texto libre solo se usa como contenido de una nota o búsqueda. No se admite una consola arbitraria.
- [WebSocket primario de Live](https://developers.openai.com/api/reference/resources/live/primary-websocket) con PCM16 mono a 24 kHz. La captura empieza al recibir `session.started`. El cierre solicita `session.close` y espera hasta cinco segundos la confirmación. No hay reconexión automática.
- [Delegación Responses](https://developers.openai.com/api/docs/guides/live-delegation) con una función estructurada, `desktop_action`. El cliente revisa las llamadas completas, evita duplicados y devuelve el resultado por `call_id` antes de continuar. Las transcripciones son informativas.
- La app no graba audio en disco, no comparte video ni captura la pantalla. Puede revisar los tres campos del ejercicio. No aprende procedimientos ni opera sobre aplicaciones arbitrarias. Las acciones aprobadas que ya comenzaron pueden terminar aunque cierres la llamada.
- No se guarda historial de conversaciones en el proyecto. Las aplicaciones externas y los proveedores pueden aplicar sus propias políticas.

## Verificación

```bash
./gradlew test
./gradlew test -Pintegration installDist
./gradlew test -Pgtk --tests '*AppTest'
```

Las pruebas predeterminadas usan JavaFX sin pantalla, eventos Live simulados y audio sintético con tuberías locales. La integración requiere el modelo descargado, Chrome, eSpeak NG y FFmpeg. Abre Chrome sin interfaz, comprueba el formulario y ejecuta los diagnósticos reales. La opción GTK abre brevemente el panel en la sesión gráfica. Ninguna prueba automatizada utiliza una clave, abre el micrófono real o inicia una llamada facturable.

Para validar el servicio real, conectá una sesión con tu clave, preguntá la hora, pedí «espacio en disco», cancelá una vez y luego confirmá una segunda solicitud. Verificá que Muna comunique el resultado, que **Finalizar sesión** apague el micrófono y que la interfaz confirme el cierre. Esta comprobación con el proveedor y hardware reales queda pendiente.
