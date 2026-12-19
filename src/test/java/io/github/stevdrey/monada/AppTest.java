package io.github.stevdrey.monada;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class AppTest {
    @Test void petAndConfirmation() throws Exception {
        var done = new CompletableFuture<Void>();
        Platform.startup(() -> {});
        Platform.runLater(() -> {
            try {
                var app = new AssistantApp();
                var window = new Stage();
                app.start(window);
                var scene = window.getScene();
                var pet = (Muna)scene.getRoot().lookup("Muna");
                assertNotNull(pet);
                pet.draw(0);
                snapshot(scene,"pet");
                click(pet);
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                snapshot(scene,"muna");
                button(scene, "Voz sí").fire();
                button(scene, "Tutorial").fire();
                assertTrue(button(scene, "Confirmar").isVisible());
                assertTrue(pet.waiting);
                snapshot(scene, "review");
                button(scene, "Cancelar").fire();
                assertFalse(pet.waiting);
                button(scene, "GPT-Live 1.2").fire();
                assertTrue(button(scene,"Conectar").isVisible());
                snapshot(scene, "live");
                button(scene, "Cancelar").fire();
                click(pet);
                assertTrue(window.getWidth() <= 108);
                app.stop();
                window.hide();
                done.complete(null);
            } catch (Throwable e) { done.completeExceptionally(e); }
        });
        try { done.get(15, TimeUnit.SECONDS); }
        finally { Platform.exit(); }
    }

    private void click(Muna pet) {
        pet.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED,0,0,0,0,MouseButton.PRIMARY,1,
                false,false,false,false,false,false,false,false,false,true,null));
    }

    private Button button(Scene scene,String label) {
        return scene.getRoot().lookupAll(".button").stream().map(Button.class::cast)
                .filter(b -> label.equals(b.getText())).findFirst().orElseThrow();
    }

    private void snapshot(Scene scene, String name) throws Exception {
        var pulse = new javafx.animation.PauseTransition(javafx.util.Duration.millis(120));
        pulse.setOnFinished(e -> Platform.exitNestedEventLoop(pulse, null));
        pulse.play();
        Platform.enterNestedEventLoop(pulse);
        assertEquals(scene.getWidth(), scene.getWindow().getWidth(), 1);
        var params = new javafx.scene.SnapshotParameters();
        params.setFill(javafx.scene.paint.Color.TRANSPARENT);
        var image = scene.getRoot().snapshot(params, null);
        var png = new BufferedImage((int) image.getWidth(),(int) image.getHeight(),BufferedImage.TYPE_INT_ARGB);
        for (int y=0; y<png.getHeight(); y++)
            for (int x=0; x<png.getWidth(); x++) png.setRGB(x,y,image.getPixelReader().getArgb(x,y));
        ImageIO.write(png,"png",new File("build/"+name+".png"));
    }
}
