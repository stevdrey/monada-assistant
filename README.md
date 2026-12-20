# Monada Assistant

Monada is a Spanish-speaking desktop assistant for Linux. Its floating companion can talk with you through [GPT-Live 1.2](https://developers.openai.com/api/docs/models/gpt-live-1.2), run a small set of approved commands, and guide you through a practice order in Chrome. You can try the tutorial by typing, without an API key.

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

## Try the guided order

1. Click **Tutorial**, then **Confirmar**. Monada opens a practice order for Ana in a separate Chrome window.
2. Type `Ana` in the customer field and enter `3` for the quantity. Type `revisa` in Monada and confirm. The assistant focuses the incorrect field and explains what to change.
3. Correct the quantity to `4` and ask for another review, or type `completa el pedido` to let the assistant fill all three fields. Check the proposed changes before confirming.
4. Edit any field after verification. The check mark disappears until the next successful review.

The exercise runs in memory. It has no server and cannot submit orders. Monada uses a temporary Chrome profile and closes its own browser window on exit. Your usual tabs stay separate.

![Verified practice order with four lunches and a 12:30 delivery](docs/pedido.png)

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

## Architecture and limits

- JavaFX displays the companion and action previews. Typed commands, local speech and Live proposals share one allowlist. Free text is limited to note content and search terms. Arbitrary shell execution is unavailable.
- The [primary Live WebSocket](https://developers.openai.com/api/reference/resources/live/primary-websocket) carries mono PCM16 at 24 kHz. Recording begins after `session.started`. The client requests `session.close`, waits up to five seconds for confirmation and never reconnects automatically.
- [Responses delegation](https://developers.openai.com/api/docs/guides/live-delegation) exposes one structured function, `desktop_action`. The client validates completed calls, deduplicates them and returns each result by `call_id`. Transcripts are for display only.
- The app can check the three practice fields. It does not capture the screen, share video, learn procedures or operate arbitrary applications. An approved action that has already started may finish after the call ends.
- Monada does not save audio or conversation history to disk. External applications and service providers have their own retention policies.

## Verification

```bash
./gradlew test
./gradlew test -Pintegration installDist
./gradlew test -Pgtk --tests '*AppTest'
```

The default suite uses headless JavaFX, simulated Live events and synthetic audio over local pipes. UI tests use temporary directories, fictional credentials and a simulated connection to verify key lookup and persistence across restarts. Integration tests require the downloaded model, Chrome, eSpeak NG and FFmpeg. They exercise the form in headless Chrome and run real diagnostic commands. The GTK option briefly displays the panel on the desktop. Automated tests use neither a real microphone nor a paid API session.

To check a real call, connect with your key, ask for the time and request `espacio en disco`. Cancel the first proposal and confirm a second request. Verify that the assistant reports the result, **Finalizar sesión** releases the microphone and the panel confirms closure. Validation with the live provider and physical audio hardware is still pending.
