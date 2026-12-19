package io.github.stevdrey.monada;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.vosk.Model;
import java.io.*;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.stevdrey.monada.Command.Action.*;

@EnabledIfSystemProperty(named="integration", matches="true")
class IntegrationTest {
    @Test void diagnosesLocalMachine() throws Exception {
        try (var desk = new Desktop()) {
            assertTrue(desk.run(Command.parse("disco")).contains("GiB"));
            assertTrue(desk.run(Command.parse("memoria")).contains("MiB"));
            assertTrue(desk.run(Command.parse("sistema")).contains("Linux"));
        }
    }

    @Test void tutorRespondsToActualFields() throws Exception {
        try (var browser = new BrowserDesk(true)) {
            assertTrue(browser.run(Command.parse("tutorial")).contains("Ana"));
            var page = browser.open();
            assertTrue(browser.run(Command.parse("lee el título")).contains("Monada"));
            page.locator("#client").fill("Ana");
            page.locator("#count").fill("3");
            assertTrue(browser.run(Command.parse("revisa")).contains("4 almuerzos"));
            assertEquals("count", page.evaluate("document.activeElement.id"));
            page.locator("#count").fill("4");
            assertTrue(browser.run(Command.parse("revisa")).contains("12:30"));
            assertTrue(browser.run(Command.parse("completa")).contains("correcto"));
            assertTrue(page.locator("#done").isVisible());
            assertEquals("12:30", page.locator("#time").inputValue());
            page.screenshot(new com.microsoft.playwright.Page.ScreenshotOptions().setPath(Path.of("build/pedido.png")));
            page.locator("#client").fill("Otra persona");
            assertTrue(page.locator("#done").isHidden());
            assertTrue(browser.run(Command.parse("revisa")).contains("Ana"));
            page.navigate("data:text/html,<input id=client>");
            assertTrue(browser.run(Command.parse("completa")).contains("primero"));
            assertEquals("", page.locator("#client").inputValue());
        }
    }

    @Test void syntheticSpanishSpeech() throws Exception {
        var audio = ProcessBuilder.startPipeline(java.util.List.of(
                new ProcessBuilder("espeak-ng","-v","es-la","-s","140","--stdout","abre la calculadora"),
                new ProcessBuilder("ffmpeg","-loglevel","error","-i","pipe:0","-ar","16000","-ac","1","-f","s16le","pipe:1")));
        try (var model = new Model(".models/vosk-model-small-es-0.42");
             var sound = new Sound(); var stream = audio.getLast().getInputStream()) {
            String text = sound.recognize(model,stream);
            assertEquals(CALCULATOR, Command.parse(text).action(), text);
        }
    }
}
