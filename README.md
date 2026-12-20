# Monada Assistant

Monada is a Spanish-speaking desktop assistant for Linux. Its floating companion can talk with you through [GPT-Live 1.2](https://developers.openai.com/api/docs/models/gpt-live-1.2), run approved commands or [guide you through a shared window](#visual-guide). You can try the order tutorial by typing, without an API key.

| Roko · Wolf | Muna · Cat |
| --- | --- |
| ![Roko at rest](docs/roko-pet.png) | ![Muna at rest](docs/pet.png) |
| ![Roko with a navy panel and orange controls](docs/roko.png) | ![Muna with a lavender panel and purple controls](docs/muna.png) |

## Quick start

The MVP targets Fedora Workstation with GNOME, PipeWire and JDK 27. Desktop actions use native applications under `/usr/bin`. Browser actions require Google Chrome Stable. The Gradle Wrapper downloads JavaFX, Playwright and other dependencies on the first build.

Run these commands from the repository root.

```bash
java -version
./monada
```

Click the floating companion to open the panel. Drag it to move it. When collapsed, the window measures 108 × 99 pixels.

### Choose a companion

Roko is the default. While idle, click the arrow beside the name in the panel or right-click the floating companion. Choose **Roko** or **Muna**. The artwork, panel colors, greeting and name in the next Live session change together. Both companions use the same voice and tools.

Monada saves the selected name in `~/.config/monada-assistant/mascot`. If the file is missing or invalid, the app starts with Roko. Switching is disabled during calls, recording, confirmations and action execution.

Press **Esc** to cancel a pending decision. With no decision pending, **Esc** ends a Live call or collapses the idle panel. Use **×** or the companion’s context menu to quit.

## Build a plane in Blender with GPT-Live 1.2

Run `./monada --avion` or select **Avión** in the expanded panel. The lesson uses the installed `/usr/bin/blender` (tested with Blender 5.3.1 on Fedora). It runs without a Blender add-on.

1. Use headphones. Choose **Abrir y conectar** or **Guardar y abrir** to start a paid voice session and open or resume a separate Blender practice window. The first demonstration builds the fuselage.
2. Look for the orange selection outline and the menu path and shortcuts in the lower-left corner of the 3D viewport. The practice window uses English menus. Try asking “¿Dónde encuentro Add y para qué sirve S Y?” The tutor explains in Spanish.
3. Say “Mostrame la siguiente pieza” and review the proposed action. Choose **Confirmar** or **Cancelar**. You can also click **Siguiente pieza** directly to approve one step. **Repetir** selects the same part and restores its view without adding geometry.
4. After the fuselage, build the canopy, wings, tail, landing gear and propeller. The examples show how to make similar shapes by hand. Monada creates the geometry directly. Return to **Layout** and **Object Mode** before continuing.
5. Use **File → Save As** in Blender to keep your work. **Finalizar sesión** stops voice. The five-minute call limit also applies here. Reopen **Avión** to resume while Monada and the practice window remain open. Closing the practice window and starting again creates a fresh lesson.

![Completed untextured trainer with a two-blade propeller](docs/airplane.png)

The [editable reference model](examples/Monada-Airplane.blend) contains 19 untextured mesh objects. It is independent of the interactive lesson.

The **Avión** session allows only start, next and repeat. A private pipe sends fixed commands to the Blender instance launched by Monada. Blender reports the current step and the local lesson text. GPT-Live receives voice and step information. The model cannot issue arbitrary Python commands, see the screen, inspect other projects or verify manual edits. The separate visual guide remains read-only. To practice offline, type `avión`, `siguiente pieza` or `repetir pieza` in the idle panel and confirm each action.

## Try the guided order

1. Click **Tutorial**, then **Confirmar**. Monada opens a practice order for Ana in a separate Chrome window.
2. Type `Ana` in the customer field and enter `3` for the quantity. Type `revisa` in Monada and confirm. The assistant focuses the incorrect field and explains what to change.
3. Correct the quantity to `4` and ask for another review, or type `completa el pedido` to let the assistant fill all three fields. Check the proposed changes before confirming.
4. Edit any field after verification. The check mark disappears until the next successful review.

The exercise runs in memory. It has no server and cannot submit orders. Monada uses a temporary Chrome profile and closes its own browser window on exit. Your usual tabs stay separate.

![Verified practice order with four lunches and a 12:30 delivery](docs/pedido.png)

## Visual guide

**Stop sharing before entering credentials, opening private data or speaking a code.** Local checks can miss sensitive information. For more control, review each step separately.

1. Open a window with fictional data, such as the practice order. Close unrelated tabs and hide notifications. Use headphones.
2. From the idle panel, choose **Guía visual**. This starts a separate workflow from the voice-only button. If needed, enter a key and choose **Guardar y elegir**. Otherwise choose **Elegir ventana**.
3. Choose one application window in GNOME. Monada starts checking the selected window locally. Click the preview to enlarge it. At this point the guide has not opened the microphone or started a paid session.
4. Choose one of the following sharing modes. Both start a paid GPT-Live call with microphone audio and video. Ask “¿Qué hago ahora? Guiame un paso a la vez.”
5. Select **Detener guía** or press **Esc** in the guide panel to end the call and release the capture. Each guide has a five-minute limit. Both modes end after eight seconds of identical images during a call, even when a page is simply idle. To restart, select the window and approve sharing again.

| Mode | What the model receives |
| --- | --- |
| **Enviar paso** | A video track showing the reviewed image. Choose **Revisar otro paso** to freeze a new local preview. Send it only when ready. The microphone remains live while reviewing subsequent steps. |
| **En vivo** | A video track updated automatically with locally cleared changes in the selected window. Changes in the same window, including tab switches, can be shared without another prompt. |

![Local preview of the fictional order before a visual session](docs/visual-preview.png)

### Privacy controls and limits

- Monada requests a single window through the [desktop portal](https://flatpak.github.io/xdg-desktop-portal/docs/doc-org.freedesktop.portal.ScreenCast.html). It excludes monitors, the camera and system audio. It does not request persistent permission.
- A local Python helper listens for accessibility focus, visibility and window activation events. It checks for [password fields](https://gnome.pages.gitlab.gnome.org/at-spi2-core/libatspi/enum.Role.html) and sensitive labels without requesting field values. Events from other applications can also stop a guide.
- The helper samples the newest available image in memory, including while waiting for a decision. It applies Tesseract locally to sparse labels and checks a second, contrast-adjusted reading for sensitive text. Rules check for login prompts, passwords, verification codes, keys, payment details and other patterns. Only inspected pixels can reach the preview or outgoing video canvas. The raw PipeWire stream never connects to the WebRTC sender.
- The capture pipeline keeps the latest frame, including the final update in a rapid burst. The consumer controls the sampling rate. A four-second gap in checked images ends the guide. During a call, repeated images cannot extend the separate eight-second inactivity deadline. [PipeWire can resend the last buffer with an updated timestamp](https://github.com/PipeWire/pipewire/blob/master/src/gst/gstpipewiresrc.c), so the guide compares image bytes. Even a small animation can count as a change. A changing image is no guarantee that every region is up to date.
- A detected risk, unreadable image, low OCR confidence, missing dependency or capture failure stops the guide. Stopping discards queued images and shuts down both video and microphone. There is no automatic resume or option to forward a rejected image.
- **This is a heuristic filter.** Unlabeled secrets, small print, nontext content and unsupported accessibility controls may escape detection. Ordinary windows can trigger false alarms. Speech is not screened. The helper needs to see pixels locally to classify them. Monada does not write frames, recognized text or recordings to disk. Stopping cannot retract images already sent. [Earlier frames can remain in the Live conversation](https://developers.openai.com/api/docs/guides/voice-webrtc#share-video).
- Java sends the SDP offer to [OpenAI's Live sessions endpoint](https://developers.openai.com/api/reference/resources/live/methods/create/). An isolated Chrome instance handles WebRTC audio and H.264 video. The key stays in Java. The visual guide has no desktop tools. It gives spoken instructions and treats window content as untrusted. The separate voice-only workflow retains its approved tools.

Visual sharing targets Fedora GNOME on Wayland with the GNOME desktop portal, Chrome Stable, PipeWire, GStreamer, Python 3, PyGObject, libportal, AT-SPI, Pillow and Tesseract. The Fedora packages for the helper include `python3-gobject-base`, `python3-pillow`, `libportal`, `at-spi2-core`, `gstreamer1-plugins-base`, `pipewire-gstreamer`, `tesseract-libs` and `tesseract-langpack-eng`. The helper also uses `spa.traineddata` when installed under `/usr/share/tesseract/tessdata`.

## Voice options

### GPT-Live 1.2

1. Use headphones and check your default microphone and audio output. Live requires PipeWire’s `pw-record` and `pw-play`.
2. Select **GPT-Live 1.2**. If Monada asks for a key, enter your OpenAI project key in the masked field.
3. Read the notice and select **Guardar y conectar** to save a new key or **Conectar** to use a configured key. Wait for the **Live** timer. The microphone stays active during the call.
4. Try saying “Enseñame a registrar un pedido.” Review each proposal. **Confirmar** runs the action and **Cancelar** returns a cancellation to the model.
5. Select **Finalizar sesión** to stop recording and playback. Sessions end automatically after five minutes. Restart manually if needed.

The project needs access to `gpt-live-1.2` for voice and `gpt-6-luna` for delegated work. OpenAI receives microphone audio and approved results, which may include system information and page titles. [Session duration and backend usage are billed separately](https://developers.openai.com/api/docs/pricing#live-session-duration). The timer limits duration. It does not enforce a spending cap. Zero data retention has not been verified. Use fictional data for demonstrations.

#### API key lookup and storage

Monada checks the following sources in order when you open Live. Blank values count as missing.

1. The `OPENAI_API_KEY` environment variable takes priority. Monada never copies it to disk.
2. The `OPENAI_API_KEY` property in `~/.config/monada-assistant/monada-secrets.properties` supplies the saved key.
3. If neither source provides a key, the panel prompts for one. **Guardar y conectar** writes it before the connection attempt. **Cancelar** discards the entry.

The file contains **plaintext**. Monada creates it with owner-only read and write permissions (`0600`) outside the project. The repository's `.gitignore` also excludes the file and temporary copies that contain its name. Keep it out of shared folders and source control. Use the environment variable if you prefer to avoid local key storage.

To replace a saved key, edit the property or remove the credentials file and reopen Live. If the environment variable is set, update or unset it and restart Monada first. If the app cannot read or save the file, it stops before connecting and reports the error without displaying the key.

### Local speech and text

Type a command while idle to use Monada without an API key. For local speech recognition and playback, install eSpeak NG, curl and unzip alongside PipeWire. Then run the setup script once.

```bash
./voz-local.sh
```

The script verifies the SHA-256 checksum of the [small Spanish Vosk model](https://alphacephei.com/vosk/models) and extracts it under `.models/`, which Git ignores. Set `MONADA_MODEL` to use a different model directory.

Select **Voz local**, wait for **Escuchando**, and say a command in Spanish. A pause, the **Terminar** button or the 12-second limit ends the turn. Select **Voz sí** to mute local replies. Web searches and GitHub still require internet access.

## Supported commands

The examples below use Spanish because the app currently recognizes Spanish commands.

| What to type or say | What happens after confirmation |
| --- | --- |
| `espacio en disco`, `memoria disponible`, `sistema` | Runs `df`, `free` or `uname` with fixed arguments and summarizes the result. |
| `abrí la calculadora`, `abrí mis archivos`, `abrí el editor` | Requests GNOME Calculator, Files or Text Editor. |
| `anotá comprar café para mañana` | Sends a note to a new document through standard input. The editor may retain drafts. |
| `busca recetas de pan`, `abrí el repositorio` | Opens a Google search or the project repository in Chrome. |
| `baja`, `sube`, `atrás`, `lee el título` | Scrolls, navigates back or reads the title of the managed page. |
| `iniciar tutorial`, `revisa`, `completa el pedido` | Opens, checks or fills the practice form. |
| `avión`, `siguiente pieza`, `repetir pieza` | Starts or resumes the Blender lesson, adds one part or highlights the current part. |

## Architecture and limits

- JavaFX displays the companion and action previews. Typed commands, local speech and Live proposals share one allowlist. Free text is limited to note content and search terms. Arbitrary shell execution is unavailable.
- The [primary Live WebSocket](https://developers.openai.com/api/reference/resources/live/primary-websocket) carries mono PCM16 at 24 kHz. Recording begins after `session.started`. The client requests `session.close`, waits up to five seconds for confirmation and never reconnects automatically.
- [Responses delegation](https://developers.openai.com/api/docs/guides/live-delegation) exposes one structured function, `desktop_action`. The client validates completed calls, deduplicates them and returns each result by `call_id`. Transcripts are for display only.
- Only the visual guide requests window capture. The voice-only and local workflows can check the three practice fields. They do not learn procedures or operate arbitrary applications. An approved action that has already started may finish after the call ends.
- Monada does not save audio or conversation history to disk. External applications and service providers have their own retention policies.

## Verification

```bash
./gradlew test
./gradlew test -Pintegration installDist
./gradlew test -Pgtk --tests '*AppTest'
```

The default suite uses headless JavaFX, simulated Live events and synthetic audio over local pipes. UI tests use temporary directories, fictional credentials and a simulated connection to verify key lookup and persistence across restarts. Integration tests require the downloaded model, Chrome, eSpeak NG and FFmpeg. They exercise the form in headless Chrome and run real diagnostic commands. The GTK option briefly displays the panel on the desktop. Automated tests use neither a real microphone nor a paid API session.

When Blender is installed, the integration suite builds all six steps in a disposable background instance. It verifies repetition, the Edit Mode guard, closed mesh volumes, absence of materials and the saved reference model.

Visual integration tests require the helper dependencies and `fc-match`. They use generated images, a synthetic GStreamer source, simulated accessibility events and two local WebRTC peers with simulated audio. The tests do not grant access to a real window. To run just the local privacy tests, use `/usr/bin/python3 -I -B src/test/python/test_screen_guard.py`.

For a manual visual check, share only a practice window. Confirm that the preview matches it and try each mode in a separate session. Use fictional data to check interruption, for example by displaying “Password” in a large font. Verify that the guide ends, the capture indicator disappears and restarting requires fresh permission. Run a second session in the same app. To test a delayed prompt after 45 seconds, update a harmless counter every two seconds until the prompt appears. Separately check that a static image triggers the inactivity cutoff. An early stop from another accessibility event does not verify the scheduled prompt.

#### Visual verification on December 20, 2026

The original missed stop could not be attributed to one cause. A local replay of the old desktop flow blocked the prompt after 667 ms. In a separate rapid-update test, the old frame-rate limiter discarded the final update. Regression tests now cover that sequence and repeated copies of a stale frame.

| GPT-Live 1.2 check | Observed result |
| --- | --- |
| GNOME window and physical microphone | The test displayed a fictional login prompt after 18 seconds. The panel reported a privacy stop about 417 ms later. None of the 10 images passed to the sender contained the test marker. |
| Second GNOME session | An accessibility event triggered a privacy stop around 12 seconds, before the scheduled 45-second prompt. The original desktop scenario remains partially verified. |
| Controlled video and synthetic voice, real API | The assistant identified both words. The local filter rejected the prompt 45.355 seconds into the timed sequence. None of the 92 outgoing images contained the marker. |

In these three checks both media tracks ended and the client received a session close acknowledgment. The temporary test harness checked for a magenta stripe on the fictional prompt at the input to the sender. This checks the specific fixture only. It cannot rule out other missed secrets.

To check a real call, connect with your key, ask for the time and request `espacio en disco`. Cancel the first proposal and confirm a second request. Verify that the assistant reports the result, **Finalizar sesión** releases the microphone and the panel confirms closure. Validation with the live provider and physical audio hardware is still pending.
