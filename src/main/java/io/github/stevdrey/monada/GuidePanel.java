package io.github.stevdrey.monada;

import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.stage.*;
import java.io.ByteArrayInputStream;
import java.util.function.Consumer;

/** All preview and consent controls belong to the local JavaFX window. */
final class GuidePanel extends VBox implements VisualGuide.Events {
    private final Label notice = new Label();
    private final ImageView thumbnail = new ImageView();
    private final Button step = action("Enviar paso", "primary", () -> send(false));
    private final Button follow = action("En vivo", "soft", () -> send(true));
    private final Button another = action("Revisar otro paso", "soft", this::review);
    private final Button stop = action("Detener guía", "stop", this::stopGuide);
    private final HBox modes = new HBox(8, step, follow);
    private final Consumer<String> finish;
    private final Consumer<String> status;
    private final VisualGuide guide;
    private Stage zoom;
    private String token;
    private boolean connected;
    private boolean reviewing;

    GuidePanel(Mascot mascot, String token, Consumer<String> status, Consumer<String> finish) {
        super(8);
        this.token = token;
        this.status = status;
        this.finish = finish;
        guide = new VisualGuide(this, mascot);
        setAlignment(Pos.CENTER);
        setFillWidth(true);
        notice.setWrapText(true);
        notice.setMaxWidth(316);
        notice.setMinHeight(Region.USE_PREF_SIZE);
        thumbnail.setFitWidth(310);
        thumbnail.setFitHeight(108);
        thumbnail.setPreserveRatio(true);
        thumbnail.setStyle("-fx-cursor: hand;");
        thumbnail.setOnMouseClicked(e -> enlarge());
        Tooltip.install(thumbnail,new Tooltip("Ampliar la imagen local"));
        notice.setText("Elegí una ventana en el selector de GNOME. Voy a revisarla localmente antes de mostrarte la vista previa.");
        getChildren().setAll(notice,stop);
        HBox.setHgrow(step,Priority.ALWAYS);
        HBox.setHgrow(follow,Priority.ALWAYS);
    }

    private Button action(String label, String style, Runnable run) {
        var button = new Button(label);
        button.getStyleClass().add(style);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setOnAction(e -> run.run());
        return button;
    }

    void selectWindow() { guide.selectWindow(); }

    private void enlarge() {
        if (zoom != null || guide.isClosed() || thumbnail.getImage() == null) return;
        var view = new ImageView(thumbnail.getImage());
        var bounds = Screen.getPrimary().getVisualBounds();
        view.setFitWidth(bounds.getWidth() * .85);
        view.setFitHeight(bounds.getHeight() * .8);
        view.setPreserveRatio(true);
        var window = new Stage();
        window.initOwner(getScene().getWindow());
        window.setTitle("Revisión local · clic para volver");
        window.setScene(new Scene(new StackPane(view)));
        window.getScene().setOnMouseClicked(e -> window.close());
        window.getScene().setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) stopGuide();
            else window.close();
        });
        window.setOnHidden(e -> { view.setImage(null); zoom = null; });
        zoom = window;
        window.show();
    }

    private void clearPreview() {
        if (zoom != null) zoom.close();
        thumbnail.setImage(null);
    }

    @Override public void preview(byte[] image, boolean first) {
        Platform.runLater(() -> {
            if (guide.isClosed()) return;
            reviewing = true;
            var local = new Image(new ByteArrayInputStream(image));
            if (local.isError()) { stopGuide(); return; }
            thumbnail.setImage(local);
            status.accept(first ? "Vista local" : "● Micrófono");
            notice.setText(first ? "Clic para ampliar. «En vivo» comparte cada cambio. La guía termina tras 8 s sin cambios."
                    : "Revisá este paso. El micrófono sigue activo.");
            follow.setVisible(first);
            follow.setManaged(first);
            getChildren().setAll(thumbnail,notice,modes,stop);
        });
    }

    private void send(boolean live) {
        if (guide.isClosed() || !reviewing) return;
        clearPreview();
        reviewing = false;
        guide.approve(live, () -> {
            guide.startCall(token);
            token = null;
        });
        if (!connected) {
            status.accept("Conectando");
            notice.setText("Conectando la guía con GPT-Live 1.2…");
            getChildren().setAll(notice,stop);
        } else display(false);
    }

    @Override public void connected(boolean continuous) {
        Platform.runLater(() -> {
            if (guide.isClosed()) return;
            connected = true;
            display(continuous);
        });
    }

    private void display(boolean continuous) {
        status.accept(continuous ? "● En vivo" : "● Por pasos");
        notice.setText(continuous
                ? "Micrófono y ventana activos. Pedime ayuda por voz. Detené la guía antes de iniciar sesión."
                : "Micrófono activo. Solo comparto el paso aprobado. Pedime ayuda y revisá otro paso cuando quieras.");
        if (continuous) getChildren().setAll(notice,stop);
        else getChildren().setAll(notice,another,stop);
    }

    private void review() {
        reviewing = true;
        status.accept("● Micrófono");
        notice.setText("Revisando la siguiente imagen en tu equipo…");
        getChildren().setAll(notice,stop);
        guide.review();
    }

    @Override public void caption(String text) {
        Platform.runLater(() -> {
            if (!guide.isClosed() && !reviewing && connected) {
                notice.setText(text.replaceAll("\\s+", " ").strip());
            }
        });
    }

    @Override public void ended(String reason) {
        Platform.runLater(() -> {
            token = null;
            clearPreview();
            finish.accept(reason);
        });
    }

    void stopGuide() {
        token = null;
        clearPreview();
        guide.close();
    }
}
