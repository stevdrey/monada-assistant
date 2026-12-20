package io.github.stevdrey.monada;

import javafx.animation.*;
import javafx.application.*;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import java.io.ByteArrayInputStream;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.*;
import javafx.util.Duration;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

public final class AssistantApp extends Application {
    private final Path preference;
    private final ApiKeyStore apiKeys;
    private final BiConsumer<LiveSession, String> connector;
    private final Consumer<GuidePanel> selectWindow;
    private Mascot mascot;
    private final MenuButton picker = new MenuButton();
    private final Desktop desktop = new Desktop();
    private final Sound sound = new Sound();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon(true).factory());
    private final ExecutorService voice = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
    private final PetCanvas pet = new PetCanvas();
    private final VBox card = new VBox(12);
    private final StackPane root = new StackPane();
    private final Label state = new Label("En reposo");
    private final Label message = new Label();
    private final ScrollPane bubble = new ScrollPane(message);
    private final TextField text = new TextField();
    private final PasswordField key = new PasswordField();
    private final Button local = button("Voz local", "soft", this::listen);
    private final Button live = button("GPT-Live 1.2", "primary", () -> toggleLive(false));
    private final Button visual = button("Guía visual", "chip", () -> toggleLive(true));
    private boolean classPaused;
    private final FlightClass classroom = new FlightClass();
    private final Button pauseClass = button("Pausar", "soft", () -> controlClass(
            classPaused ? Command.Action.CLASS_RESUME : Command.Action.CLASS_PAUSE));
    private final Button repeatClass = button("Repetir", "soft", () -> controlClass(Command.Action.CLASS_REPEAT));
    private final MenuButton level = new MenuButton("Principiante");
    private final Button inspect = button("Ver Blender", "chip", () -> {
        if (this.session != null) reviewBlender(this.session::inspectBlender);
    });
    private final Button solo = button("Sin pistas", "chip", () -> controlClass(
            classroom.demo() ? Command.Action.CLASS_PRACTICE : Command.Action.CLASS_SOLO));
    private final HBox classActions = new HBox(6,pauseClass,repeatClass,inspect);
    private final HBox classLevel = new HBox(8,level,solo);
    private boolean reviewing;
    private boolean privacyStop;
    private Stage preview;
    private final Button nextPiece = button("Siguiente pieza", "primary", () -> teach(Command.Action.PLANE_NEXT));
    private final Button repeatPiece = button("Repetir", "soft", () -> teach(Command.Action.PLANE_REPEAT));
    private final HBox lessonActions = new HBox(8,nextPiece,repeatPiece);
    private final HBox voiceActions = new HBox(8,live,local);
    private final Button speak = button("Voz sí", "tiny", this::toggleSpeaker);
    private final Button accept = button("Confirmar", "primary", this::approve);
    private final Button reject = button("Cancelar", "soft", this::cancel);
    private final HBox choice = new HBox(8, reject, accept);
    private final HBox shortcuts = new HBox(6);
    private final HBox composer = new HBox(6);
    private final Timeline timer = new Timeline(new KeyFrame(Duration.seconds(1), e -> tick()));
    private Stage stage;
    private boolean expanded, dragged, muted, busy, preparing, recording, consent, ending;
    private boolean needsKey;
    private boolean visualConsent;
    private boolean planeMode;
    private GuidePanel guide;
    private double dx, dy;
    private long since;
    private Command pending;
    private Consumer<String> callback;
    private LiveSession session;
    private String caption = "";
    private boolean lastUser;
    private volatile int turn;

    public AssistantApp() {
        this(Path.of(System.getProperty("user.home"), ".config", "monada-assistant"),
                System::getenv, LiveSession::connect, GuidePanel::selectWindow);
    }

    AssistantApp(Path directory, Function<String, String> environment, BiConsumer<LiveSession, String> connector,
                 Consumer<GuidePanel> selectWindow) {
        this.preference = directory.resolve("mascot");
        this.apiKeys = new ApiKeyStore(directory, environment);
        this.connector = connector;
        this.selectWindow = selectWindow;
    }

    @Override public void start(Stage window) {
        stage = window;
        stage.initStyle(StageStyle.TRANSPARENT);
        stage.setAlwaysOnTop(true);
        stage.setResizable(false);
        Scene scene = new Scene(root, 108, 99, Color.TRANSPARENT);
        scene.getStylesheets().add(getClass().getResource("/muna.css").toExternalForm());
        stage.setTitle("Monada Assistant");
        stage.setScene(scene);
        root.setAlignment(Pos.CENTER);
        root.getChildren().add(pet);
        applyMascot(Mascot.load(preference));
        build();
        drag(pet);
        pet.setOnMouseClicked(e -> {
            if (!dragged && e.getButton() == MouseButton.PRIMARY) collapse();
        });
        var menu = new ContextMenu();
        var quit = new MenuItem("Salir de Monada");
        quit.setOnAction(e -> Platform.exit());
        for (var option : Mascot.values()) {
            picker.getItems().add(choiceFor(option));
            menu.getItems().add(choiceFor(option));
        }
        menu.getItems().addAll(new SeparatorMenuItem(),quit);
        pet.setOnContextMenuRequested(e -> menu.show(pet, e.getScreenX(), e.getScreenY()));
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) collapse();
        });
        timer.setCycleCount(Animation.INDEFINITE);
        var bounds = Screen.getPrimary().getVisualBounds();
        stage.setX(bounds.getMaxX() - 136);
        stage.setY(bounds.getMaxY() - 132);
        stage.show();
        if (getParameters() != null && (getParameters().getRaw().contains("--avion")
                || getParameters().getRaw().contains("--voz"))) {
            collapse();
            beginLive(false, getParameters().getRaw().contains("--avion"));
        }
    }

    private MenuItem choiceFor(Mascot option) {
        var item = new MenuItem(option.displayName + " · " + option.animal);
        item.disableProperty().bind(picker.disableProperty());
        item.setOnAction(e -> {
            if (picker.isDisabled() || mascot == option) return;
            sound.silence();
            applyMascot(option);
            try {
                option.save(preference);
            } catch (IOException error) {
                show("No pude guardar la mascota. El cambio vale para esta sesión.");
            }
        });
        return item;
    }

    private void applyMascot(Mascot choice) {
        mascot = choice;
        picker.setText(choice.displayName);
        picker.setAccessibleText("Cambiar mascota · " + choice.displayName);
        pet.select(choice);
        card.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("roko"), choice == Mascot.ROKO);
        message.setText("¡Hola! Soy " + choice.displayName + ". Puedo guiarte en Blender o ayudarte a practicar un pedido.");
    }

    private void build() {
        card.getStyleClass().add("card");
        StackPane avatar = new StackPane();
        avatar.setId("avatar");
        avatar.setMinSize(86,80);
        avatar.setMaxSize(86,80);
        picker.getStyleClass().add("name");
        picker.setTooltip(new Tooltip("Cambiar mascota"));
        var brand = new Label("MONADA");
        brand.getStyleClass().add("brand");
        state.getStyleClass().add("state");
        var info = new VBox(1,brand,picker,state);
        HBox.setHgrow(info,Priority.ALWAYS);
        var minimize = button("−", "icon", this::collapse);
        minimize.setAccessibleText("Minimizar");
        var exit = button("×", "icon", Platform::exit);
        exit.setAccessibleText("Salir");
        var header = new HBox(4,avatar,info,speak,minimize,exit);
        header.setAlignment(Pos.CENTER_LEFT);
        drag(info);
        speak.setTooltip(new Tooltip("Activar o silenciar las respuestas locales"));
        message.setWrapText(true);
        message.setMaxWidth(315);
        message.setMinHeight(Region.USE_PREF_SIZE);
        message.getStyleClass().add("message");
        bubble.setFitToWidth(true);
        bubble.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        bubble.setMinHeight(86);
        VBox.setVgrow(bubble, Priority.ALWAYS);
        message.textProperty().addListener((o,old,next) -> bubble.setVvalue(session != null && pending == null ? 1 : 0));

        shortcuts.getChildren().addAll(visual,shortcut("Tutorial","tutorial"),
                shortcut("Disco","disco"),shortcut("Ayuda","ayuda"));
        visual.setTooltip(new Tooltip("Compartir una ventana con GPT-Live 1.2"));
        text.setPromptText("Escribí un comando…");
        text.setOnAction(e -> submit());
        HBox.setHgrow(text,Priority.ALWAYS);
        var send = button("↑","send",this::submit);
        send.setAccessibleText("Enviar comando");
        composer.getChildren().addAll(text,send);
        key.setPromptText("Clave de API de OpenAI");
        key.setOnAction(e -> { if (consent) approve(); });
        for (Button button : new Button[]{live,local,accept,reject,nextPiece,repeatPiece,pauseClass,repeatClass}) {
            button.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(button,Priority.ALWAYS);
        }
        live.setPrefWidth(174);
        local.setPrefWidth(135);
        accept.setPrefWidth(170);
        reject.setPrefWidth(135);
        level.getStyleClass().add("level");
        level.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(level,Priority.ALWAYS);
        for (var action : new Command.Action[]{Command.Action.CLASS_BEGINNER, Command.Action.CLASS_INTERMEDIATE,
                Command.Action.CLASS_EXPERT}) {
            var item = new MenuItem(levelName(action));
            item.setOnAction(e -> controlClass(action));
            level.getItems().add(item);
        }
        card.getChildren().addAll(header,bubble,shortcuts,composer,key,choice,lessonActions,classLevel,classActions,voiceActions);
        refresh();
    }

    private Button shortcut(String label, String input) {
        return button(label,"chip",() -> request(Command.parse(input), null));
    }

    private Button button(String label, String style, Runnable action) {
        var button = new Button(label);
        button.getStyleClass().add(style);
        button.setOnAction(e -> action.run());
        return button;
    }

    private void drag(Node node) {
        node.setOnMousePressed(e -> {
            dragged = false;
            dx = stage.getX() - e.getScreenX();
            dy = stage.getY() - e.getScreenY();
        });
        node.setOnMouseDragged(e -> {
            if (!e.isPrimaryButtonDown() || e.isStillSincePress()) return;
            dragged = true;
            position(e.getScreenX()+dx,e.getScreenY()+dy,stage.getWidth(),stage.getHeight());
        });
    }

    private void position(double x, double y, double w, double h) {
        var bounds = Screen.getScreensForRectangle(x,y,w,h).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        stage.setX(Math.clamp(x,bounds.getMinX(),Math.max(bounds.getMinX(),bounds.getMaxX()-w)));
        stage.setY(Math.clamp(y,bounds.getMinY(),Math.max(bounds.getMinY(),bounds.getMaxY()-h)));
    }

    private void collapse() {
        if (guide != null) { guide.stopGuide(); return; }
        if (pending != null || consent) { cancel(); return; }
        if (session != null) { toggleLive(false); return; }
        if (recording || preparing) {
            turn++;
            recording = preparing = false;
            sound.stopInput();
            show("Micrófono apagado.");
        }
        expanded = !expanded;
        double width = expanded ? 376 : 108;
        double height = expanded ? 394 : 99;
        double x = stage.getX()+stage.getWidth()-width, y = stage.getY()+stage.getHeight()-height;
        if (expanded) {
            root.getChildren().setAll(card);
            pet.setScaleX(.81);
            pet.setScaleY(.81);
            ((StackPane)card.lookup("#avatar")).getChildren().setAll(pet);
            text.requestFocus();
        } else {
            ((StackPane)card.lookup("#avatar")).getChildren().clear();
            pet.setScaleX(1);
            pet.setScaleY(1);
            root.getChildren().setAll(pet);
        }
        stage.setWidth(width);
        stage.setHeight(height);
        position(x,y,width,height);
    }

    private void toggleSpeaker() {
        muted = !muted;
        if (muted) sound.silence();
        speak.setText(muted ? "Voz no" : "Voz sí");
    }

    private void submit() {
        if (text.getText().isBlank()) return;
        var command = Command.parse(text.getText());
        text.clear();
        request(command,null);
    }

    private void request(Command command, Consumer<String> reply) {
        if (busy || reviewing || pending != null || consent || recording || preparing || ending || guide != null) {
            if (reply != null) reply.accept("Ocupado. No se ejecutó la solicitud.");
            return;
        }
        sound.silence();
        if (reply != null && session != null && !planeMode && command.action().classroom()) {
            reply.accept(controlClass(command.action()));
            return;
        }
        if (command.action() == Command.Action.ANSWER) {
            show(command.value());
            if (!muted) sound.speak(command.value());
            return;
        }
        pending = command;
        callback = reply;
        show((reply == null ? "" : "Se compartirá el resultado con GPT-Live.\n") + command.preview());
        if (!muted && session == null) sound.speak("Revisá la acción y confirmá en pantalla.");
    }

    private String levelName(Command.Action action) {
        return switch (action) {
            case CLASS_INTERMEDIATE -> "Intermedio";
            case CLASS_EXPERT -> "Experto";
            default -> "Principiante";
        };
    }

    private void clearReview() {
        reviewing = false;
        if (preview != null) preview.close();
        preview = null;
    }

    private void reviewBlender(Consumer<byte[]> reply) {
        var call = session;
        if (call == null || ending || reviewing || pending != null || busy || !classroom.active()) {
            reply.accept(null);
            return;
        }
        reviewing = true;
        show("Revisando solo la ventana de Blender de la clase en tu equipo…");
        var request = classroom.snapshot();
        request.whenComplete((png, error) -> Platform.runLater(() -> {
            if (call != session || !reviewing || ending) return;
            if (error != null || !classroom.current(request)) {
                classroom.discard(request);
                reviewing = false;
                if (error instanceof WindowCapture.PrivateFrame) {
                    privacyStop = true;
                    ending = true;
                    classroom.interrupted();
                    call.close();
                    show("Posible dato sensible. Apagando el micrófono. No se compartió la imagen.");
                    return;
                }
                reply.accept(null);
                show("No pude verificar la ventana. No se envió la imagen. El micrófono sigue activo.");
                return;
            }
            var image = new Image(new ByteArrayInputStream(png));
            if (image.isError()) {
                classroom.discard(request);
                reviewing = false;
                reply.accept(null);
                show("No pude mostrar la vista. No la compartí.");
                return;
            }
            var window = new Stage();
            preview = window;
            window.initOwner(stage);
            window.setTitle("Monada · Solo esta imagen de Blender");
            var view = new ImageView(image);
            var bounds = Screen.getPrimary().getVisualBounds();
            view.setPreserveRatio(true);
            view.setFitWidth(Math.min(image.getWidth(), bounds.getWidth() * .78));
            view.setFitHeight(Math.min(image.getHeight(), bounds.getHeight() * .72));
            var notice = new Label("Revisá la imagen antes de enviarla a OpenAI. El filtro puede fallar. Micrófono activo.");
            notice.setStyle("-fx-text-fill:white;");
            notice.setWrapText(true);
            var cancel = button("Cancelar", "soft", window::close);
            var send = button("Enviar esta imagen", "primary", () -> {
                if (!reviewing || session != call || ending || !classroom.current(request)) {
                    window.close();
                    return;
                }
                reviewing = false;
                window.close();
                reply.accept(png);
                show("Compartiste una imagen de Blender. Pedime otra revisión cuando quieras.");
            });
            var row = new HBox(12,notice,cancel,send);
            row.setAlignment(Pos.CENTER_RIGHT);
            var pane = new VBox(12,view,row);
            pane.setPadding(new Insets(14));
            pane.setStyle("-fx-background-color:#142338;");
            var scene = new Scene(pane);
            scene.getStylesheets().add(getClass().getResource("/muna.css").toExternalForm());
            scene.setOnKeyPressed(e -> { if (e.getCode() == KeyCode.ESCAPE) window.close(); });
            window.setScene(scene);
            var expiry = new PauseTransition(Duration.seconds(40));
            expiry.setOnFinished(e -> window.close());
            window.setOnHidden(e -> {
                expiry.stop();
                classroom.discard(request);
                view.setImage(null);
                preview = null;
                if (reviewing && session == call && !ending) {
                    reviewing = false;
                    reply.accept(null);
                    show("No se compartió la imagen.");
                }
            });
            window.show();
            expiry.play();
        }));
    }

    private String controlClass(Command.Action action) {
        var call = session;
        if (call == null || ending || planeMode) return "La clase no está disponible.";
        String result = classroom.control(action, cue -> Platform.runLater(() -> {
            if (session != call || ending) return;
            if (pending == null && !busy) show(cue);
            call.classCue(cue);
        }));
        if (action == Command.Action.CLASS_PAUSE) classPaused = true;
        if (action == Command.Action.CLASS_RESUME || action == Command.Action.CLASS_WATCH
                || action == Command.Action.CLASS_PRACTICE) classPaused = false;
        level.setText(levelName(classroom.level()));
        pauseClass.setText(classPaused ? "Continuar" : "Pausar");
        show(result);
        return result;
    }

    private void teach(Command.Action action) {
        if (!planeMode || session == null || since == 0 || busy || pending != null || ending) return;
        // The start consent and the two lesson buttons are direct user approvals.
        var call = session;
        runApproved(new Command(action, ""), result -> {
            if (call == session && !ending) call.explainStep(result);
        });
    }

    private void approve() {
        if (consent) { connect(); return; }
        if (pending == null || busy || ending) return;
        Command command = pending;
        var result = callback;
        pending = null;
        callback = null;
        runApproved(command, result);
    }

    private void runApproved(Command command, Consumer<String> result) {
        busy = true;
        sound.silence();
        show("Un momento…");
        worker.execute(() -> {
            String output;
            try { output = desktop.run(command); }
            catch (Exception | LinkageError failure) {
                output = "No pude completar la acción. Revisá que la aplicación esté instalada y disponible.";
            }
            String response = output;
            Platform.runLater(() -> {
                busy = false;
                show(response);
                if (result != null) result.accept(response);
                else if (!muted) sound.speak(response);
            });
        });
    }

    private void cancel() {
        var result = callback;
        callback = null;
        pending = null;
        consent = false;
        key.clear();
        sound.silence();
        show("Cancelado. No ejecuté la acción.");
        if (result != null) result.accept("Cancelado por el usuario. No se ejecutó.");
    }

    private void listen() {
        if (recording) { sound.stopInput(); return; }
        sound.silence();
        preparing = true;
        int id = ++turn;
        show("Preparando el reconocimiento local…");
        voice.execute(() -> {
            try {
                String transcript = sound.listen(() -> turn == id, () -> Platform.runLater(() -> {
                    if (turn != id) { sound.stopInput(); return; }
                    preparing = false;
                    recording = true;
                    show("Te escucho. Hablá y hacé una pausa o pulsá Terminar.");
                }));
                Platform.runLater(() -> {
                    if (turn != id) return;
                    preparing = recording = false;
                    if (transcript.isBlank()) show("No escuché nada. Revisá tu micrófono y probá otra vez.");
                    else request(Command.parse(transcript),null);
                });
            } catch (Exception | LinkageError failure) {
                Platform.runLater(() -> {
                    if (turn != id) return;
                    preparing = recording = false;
                    show(failure instanceof FileNotFoundException ? "Falta el modelo local. Ejecutá ./voz-local.sh."
                            : "No pude escuchar. Revisá PipeWire y el modelo local.");
                });
            }
        });
    }

    private void toggleLive(boolean visualMode) {
        if (guide != null) return;
        sound.silence();
        if (session != null) {
            ending = true;
            clearReview();
            classroom.disconnect();
            pending = null;
            callback = null;
            timer.stop();
            show("Cerrando GPT-Live…");
            session.close();
        } else beginLive(visualMode, false);
    }

    private void beginLive(boolean visualMode, boolean plane) {
        try {
            visualConsent = visualMode;
            planeMode = plane;
            showConsent(apiKeys.resolve("").isEmpty());
        } catch (IOException error) {
            show("No pude leer monada-secrets.properties. Revisá el archivo y sus permisos.");
        }
    }

    private void showConsent(boolean promptForKey) {
        needsKey = promptForKey;
        consent = true;
        String details = planeMode
                ? "Abrir o retomar el avión en Blender. GPT-Live 1.2 recibe tu voz y el paso de la lección. Sin captura de pantalla. Con costo, máx. 5 min."
                : visualConsent
                ? "Elegí una ventana. Al compartir, OpenAI recibe voz e imágenes. Tiene costo (máx. 5 min). El filtro puede fallar. Ocultá claves y accesos."
                : "OpenAI recibe voz y resultados. Con costo, máx. 5 min. La clase abre Blender por voz. Solo envío imágenes de la clase si las aprobás.";
        show(details + (needsKey ? "\nLa clave se guardará sin cifrar en tu perfil local." : "\nUsá auriculares."));
        if (needsKey) key.requestFocus();
    }

    private void connect() {
        String token;
        try {
            token = apiKeys.resolve(needsKey ? key.getText() : "");
        } catch (IllegalArgumentException invalid) {
            show("Revisá la clave. Debe ir en una sola línea y sin espacios.");
            key.requestFocus();
            return;
        } catch (IOException error) {
            key.clear();
            consent = false;
            show("No pude acceder a monada-secrets.properties. Revisá sus permisos. No se inició la sesión.");
            return;
        }
        if (token.isEmpty()) {
            showConsent(true);
            return;
        }
        key.clear();
        consent = false;
        if (visualConsent) {
            openGuide(token);
            return;
        }
        int id = ++turn;
        caption = "";
        since = 0;
        session = new LiveSession(mascot, new LiveProtocol.Events() {
            private void update(Runnable action) {
                Platform.runLater(() -> { if (id == turn && session != null) action.run(); });
            }
            @Override public void ready() {
                update(() -> {
                    if (ending) return;
                    since = System.nanoTime();
                    timer.playFromStart();
                    show(planeMode ? "En línea." : "En línea. Probá decir «Quiero aprender a hacer un avión sencillo en Blender».");
                    if (planeMode) teach(Command.Action.PLANE_START);
                });
            }
            @Override public void audio(byte[] pcm) { }
            @Override public void caption(boolean user, String delta) {
                update(() -> {
                    if (ending) return;
                    if (lastUser != user) caption = "";
                    lastUser = user;
                    caption += delta;
                    if (caption.length() > 350) caption = caption.substring(caption.length()-350);
                    if (pending == null && !busy) message.setText((user ? "Vos · " : mascot.displayName + " · ") + caption);
                });
            }
            @Override public void reviewBlender(Consumer<byte[]> reply) {
                update(() -> AssistantApp.this.reviewBlender(reply));
            }
            @Override public void propose(Command command, Consumer<String> result) {
                update(() -> request(command,result));
            }
            @Override public void ended(String status) {
                update(() -> {
                    timer.stop();
                    clearReview();
                    String recovery = ending ? "" : classroom.interrupted();
                    session = null;
                    ending = false;
                    pending = null;
                    callback = null;
                    caption = "";
                    show((privacyStop ? "Posible dato sensible. Imagen bloqueada y micrófono apagado." : status) + recovery);
                    privacyStop = false;
                });
            }
        }, Sound::pipe, planeMode);
        show("Conectando a GPT-Live 1.2…");
        connector.accept(session, token);
    }

    private void openGuide(String token) {
        guide = new GuidePanel(mascot, token, status -> {
            if (guide == null) return;
            state.setText(status);
            pet.listening = status.startsWith("●");
            pet.waiting = !pet.listening;
        }, reason -> {
            card.getChildren().remove(guide);
            guide = null;
            show(reason);
        });
        VBox.setVgrow(guide, Priority.ALWAYS);
        card.getChildren().add(guide);
        refresh();
        selectWindow.accept(guide);
    }

    private void tick() {
        long seconds = (System.nanoTime()-since) / 1_000_000_000;
        state.setText("● Live %02d:%02d".formatted(seconds/60,seconds%60));
    }

    private void show(String status) {
        message.setText(status);
        refresh();
    }

    private void visible(Node node, boolean visible) {
        node.setManaged(visible);
        node.setVisible(visible);
    }

    private void refresh() {
        boolean online = session != null;
        boolean choosing = pending != null || consent;
        boolean idle = !busy && !recording && !preparing && !online && !choosing && guide == null;
        visible(bubble,guide == null);
        visible(voiceActions,guide == null);
        visible(lessonActions,planeMode && online && since > 0 && !choosing && !ending);
        visible(classActions,online && !planeMode && !choosing && !ending && classroom.active());
        visible(classLevel,classActions.isVisible());
        solo.setText(classroom.demo() ? "Practicar" : "Sin pistas");
        classActions.setDisable(reviewing);
        classLevel.setDisable(reviewing);
        lessonActions.setDisable(busy);
        picker.setDisable(!idle);
        visible(shortcuts,idle);
        visible(composer,idle);
        visible(choice,choosing);
        visible(key,consent && needsKey);
        visible(local,!online && !choosing);
        visible(live,online || !choosing);
        visible(speak,!online && guide == null);
        local.setDisable(preparing || busy);
        local.setText(recording ? "Terminar" : "Voz local");
        live.setText(online ? "Finalizar sesión" : "GPT-Live 1.2");
        live.setDisable(ending || !online && !idle);
        live.setStyle(online ? "-fx-background-color: #b53556; -fx-text-fill: white;" : "");
        accept.setText(!consent ? "Confirmar" : needsKey ? "Guardar y conectar" : "Conectar");
        if (consent && visualConsent) accept.setText(needsKey ? "Guardar y elegir" : "Elegir ventana");
        if (consent && planeMode) accept.setText(needsKey ? "Guardar y abrir" : "Abrir y conectar");
        if (guide != null) {
            pet.waiting = true;
            pet.listening = false;
            state.setText("Selección local");
            return;
        }
        pet.waiting = choosing;
        pet.listening = recording || online && since > 0 && !ending;
        if (online && since > 0 && !ending) tick();
        else state.setText(online ? (ending ? "Cerrando" : "Conectando") : choosing ? "Tu decisión"
                : recording ? "● Escuchando" : busy || preparing ? "Trabajando" : "En reposo");
    }

    @Override public void stop() {
        clearReview();
        classroom.close();
        key.clear();
        if (guide != null) guide.stopGuide();
        if (session != null) session.close();
        timer.stop();
        turn++;
        sound.stopInput();
        sound.silence();
        voice.execute(sound::close);
        voice.shutdown();
        worker.execute(desktop::close);
        worker.shutdown();
        try { worker.awaitTermination(2,TimeUnit.SECONDS); }
        catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
    }
}
