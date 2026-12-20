package io.github.stevdrey.monada;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.io.TempDir;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class AppTest {
    @Test void petAndConfirmation(@TempDir Path home) throws Exception {
        var file = home.resolve("profile/mascot");
        var done = new CompletableFuture<Void>();
        Platform.startup(() -> {});
        Platform.runLater(() -> {
            try {
                var tokens = new ArrayList<String>();
                BiConsumer<LiveSession, String> connect = (session, token) -> {
                    tokens.add(token);
                    session.ended("Prueba completada");
                };
                var environment = new HashMap<String,String>();
                var fixture = Files.readAllBytes(Path.of("docs/pedido.png"));
                var app = new AssistantApp(file.getParent(), environment::get, connect,
                        panel -> panel.preview(fixture,true));
                var window = new Stage();
                app.start(window);
                var scene = window.getScene();
                var pet = (PetCanvas)scene.getRoot().lookup("PetCanvas");
                assertNotNull(pet);
                pet.draw(0);
                snapshot(scene,"roko-pet");
                click(pet);
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                var picker = (MenuButton)scene.getRoot().lookup(".name");
                assertEquals("Roko",picker.getText());
                snapshot(scene,"roko");
                var draft = (TextField)scene.getRoot().lookup(".text-field");
                draft.setText("sistema");
                picker.show();
                var popup = Window.getWindows().stream()
                        .filter(w -> w instanceof ContextMenu && w.isShowing()).findFirst().orElseThrow();
                snapshot(popup.getScene(),"options");
                picker.getItems().get(1).fire();
                picker.hide();
                assertEquals("Muna",picker.getText());
                assertEquals(Mascot.MUNA,Mascot.load(file));
                assertEquals("sistema",draft.getText());
                draft.clear();
                snapshot(scene,"muna");
                click(pet);
                snapshot(scene,"pet");
                click(pet);
                picker.getItems().getFirst().fire();
                assertEquals(Mascot.ROKO,Mascot.load(file));
                assertEquals("Roko",picker.getText());
                button(scene, "Voz sí").fire();
                button(scene, "Tutorial").fire();
                assertTrue(button(scene, "Confirmar").isVisible());
                assertTrue(pet.waiting);
                assertTrue(picker.isDisabled());
                picker.getItems().get(1).fire();
                assertEquals("Roko",picker.getText());
                snapshot(scene, "review");
                button(scene, "Cancelar").fire();
                assertFalse(pet.waiting);
                button(scene, "GPT-Live 1.2").fire();
                var password = (PasswordField)scene.getRoot().lookup(".password-field");
                assertTrue(password.isVisible());
                assertTrue(button(scene,"Guardar y conectar").isVisible());
                snapshot(scene, "live");
                password.setText("cancelled-fixture");
                button(scene, "Cancelar").fire();
                assertTrue(password.getText().isEmpty());
                var credentials = file.resolveSibling("monada-secrets.properties");
                assertFalse(Files.exists(credentials));
                assertTrue(tokens.isEmpty());
                button(scene, "Guía visual").fire();
                assertTrue(password.isVisible());
                snapshot(scene, "visual-key");
                button(scene, "Cancelar").fire();
                environment.put("OPENAI_API_KEY", "env-fixture");
                button(scene,"Avión").fire();
                snapshot(scene, "plane-consent");
                assertTrue(button(scene,"Abrir y conectar").isVisible());
                assertFalse(password.isVisible());
                button(scene,"Cancelar").fire();
                assertTrue(tokens.isEmpty());
                button(scene, "Guía visual").fire();
                snapshot(scene, "visual-consent");
                button(scene, "Elegir ventana").fire();
                snapshot(scene, "visual-preview");
                assertTrue(button(scene,"Enviar paso").isVisible());
                assertTrue(button(scene,"En vivo").isVisible());
                assertTrue(picker.isDisabled());
                button(scene, "Detener guía").fire();
                pulse();
                assertNull(scene.getRoot().lookup("GuidePanel"));
                assertFalse(picker.isDisabled());
                assertTrue(tokens.isEmpty());
                button(scene, "GPT-Live 1.2").fire();
                assertFalse(password.isVisible());
                button(scene, "Conectar").fire();
                pulse();
                assertEquals(List.of("env-fixture"), tokens);
                assertFalse(Files.exists(credentials));
                environment.clear();
                tokens.clear();
                // If the path becomes unusable while the prompt is open, do not connect.
                button(scene, "GPT-Live 1.2").fire();
                Files.createDirectory(credentials);
                password.setText("unsaved-fixture");
                button(scene,"Guardar y conectar").fire();
                assertTrue(tokens.isEmpty());
                assertTrue(password.getText().isEmpty());
                assertFalse(password.isVisible());
                Files.delete(credentials);
                button(scene, "GPT-Live 1.2").fire();
                password.setText("manual-fixture");
                button(scene,"Guardar y conectar").fire();
                assertTrue(password.getText().isEmpty());
                assertEquals(List.of("manual-fixture"),tokens);
                assertTrue(Files.isRegularFile(credentials));
                pulse();
                picker.getItems().get(1).fire();
                click(pet);
                assertTrue(window.getWidth() <= 108);
                app.stop();
                var reopened = new AssistantApp(file.getParent(), name -> null, connect,
                        panel -> fail("Unexpected capture"));
                var next = new Stage();
                reopened.start(next);
                window.hide();
                var nextScene = next.getScene();
                var nextPet = (PetCanvas)nextScene.getRoot().lookup("PetCanvas");
                assertTrue(nextPet.getAccessibleText().startsWith("Muna"));
                click(nextPet);
                button(nextScene, "GPT-Live 1.2").fire();
                assertFalse(nextScene.getRoot().lookup(".password-field").isVisible());
                snapshot(nextScene, "live-saved");
                button(nextScene, "Conectar").fire();
                assertEquals(List.of("manual-fixture", "manual-fixture"), tokens);
                pulse();
                reopened.stop();
                next.hide();
                done.complete(null);
            } catch (Throwable e) { done.completeExceptionally(e); }
        });
        try { done.get(15, TimeUnit.SECONDS); }
        finally { Platform.exit(); }
    }

    private void click(PetCanvas pet) {
        pet.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED,0,0,0,0,MouseButton.PRIMARY,1,
                false,false,false,false,false,false,false,false,false,true,null));
    }

    private Button button(Scene scene,String label) {
        return scene.getRoot().lookupAll(".button").stream().map(Button.class::cast)
                .filter(b -> label.equals(b.getText())).findFirst().orElseThrow();
    }

    private void pulse() {
        var pulse = new javafx.animation.PauseTransition(javafx.util.Duration.millis(120));
        pulse.setOnFinished(e -> Platform.exitNestedEventLoop(pulse, null));
        pulse.play();
        Platform.enterNestedEventLoop(pulse);
    }

    private void snapshot(Scene scene, String name) throws Exception {
        pulse();
        assertEquals(scene.getWidth(), scene.getWindow().getWidth(), 1);
        if (scene.getRoot().lookup("PetCanvas") instanceof PetCanvas pet) pet.draw(0);
        var params = new javafx.scene.SnapshotParameters();
        params.setFill(javafx.scene.paint.Color.TRANSPARENT);
        var image = scene.getRoot().snapshot(params, null);
        var png = new BufferedImage((int) image.getWidth(),(int) image.getHeight(),BufferedImage.TYPE_INT_ARGB);
        for (int y=0; y<png.getHeight(); y++)
            for (int x=0; x<png.getWidth(); x++) png.setRGB(x,y,image.getPixelReader().getArgb(x,y));
        ImageIO.write(png,"png",new File("build/"+name+".png"));
    }
}
