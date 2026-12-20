package io.github.stevdrey.monada;

import com.microsoft.playwright.*;
import com.microsoft.playwright.options.WaitUntilState;
import java.io.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static io.github.stevdrey.monada.Command.Action.*;

/** Playwright is confined to the single desktop worker. */
final class BrowserDesk implements AutoCloseable {
    private final boolean headless;
    private Playwright engine;
    private Browser browser;
    private Page page;
    private String lessonUrl;

    BrowserDesk(boolean headless) { this.headless = headless; }

    Page open() {
        if (engine == null) {
            engine = Playwright.create(new Playwright.CreateOptions().setEnv(Map.of(
                    "PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD","1", "OPENAI_API_KEY","")));
        }
        if (browser == null || !browser.isConnected()) {
            var env = new HashMap<>(System.getenv());
            env.remove("OPENAI_API_KEY");
            browser = engine.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome")
                    .setChromiumSandbox(true).setHeadless(headless).setEnv(env).setTimeout(12_000));
            page = null;
        }
        if (page == null || page.isClosed()) {
            page = browser.newPage(new Browser.NewPageOptions().setAcceptDownloads(false));
            page.setDefaultTimeout(3500);
            page.setDefaultNavigationTimeout(12000);
        }
        return page;
    }

    String run(Command command) throws IOException {
        var action = command.action();
        if (action == LESSON || action == GITHUB || action == SEARCH) {
            String url = switch (action) {
                case LESSON -> lesson();
                case GITHUB -> "https://github.com/stevdrey/monada-assistant";
                default -> "https://www.google.com/search?q=" + URLEncoder.encode(command.value(), StandardCharsets.UTF_8);
            };
            open().navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
            page.bringToFront();
            if (action == LESSON) {
                page.evaluate("() => document.addEventListener('input', () => document.getElementById('done').hidden = true)");
            }
            return action == LESSON ? guide() : "Página abierta en la ventana de Monada.";
        }
        if (page == null || page.isClosed() || !browser.isConnected())
            return "Primero abrí el tutorial o hacé una búsqueda con Monada.";
        page.bringToFront();
        return switch (action) {
            case READ_TITLE -> "Título de la página: " + page.title().replaceAll("[\\p{Cc}\\p{Cf}]", " ")
                    .codePoints().limit(140).collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append);
            case BACK -> page.goBack() == null ? "Revisá la página. Puede que no haya una anterior." : "Volví a la página anterior.";
            case DOWN, UP -> {
                page.evaluate("direction => scrollBy(0, direction * innerHeight * .75)", action == DOWN ? 1 : -1);
                yield "Desplacé la página.";
            }
            case CHECK, DEMONSTRATE -> {
                if (!page.url().equals(lessonUrl)) yield "Abrí primero el tutorial de pedidos.";
                if (action == DEMONSTRATE) {
                    page.locator("#client").fill("Ana");
                    page.locator("#count").fill("4");
                    page.locator("#time").fill("12:30");
                }
                yield guide();
            }
            default -> throw new IllegalArgumentException();
        };
    }

    private String lesson() throws IOException {
        try (var stream = getClass().getResourceAsStream("/pedido.html")) {
            lessonUrl = "data:text/html;base64," + Base64.getEncoder().encodeToString(stream.readAllBytes());
            return lessonUrl;
        }
    }

    private String guide() {
        for (var field : List.of("client", "count", "time")) {
            var input = page.locator("#" + field);
            String actual = input.inputValue().strip();
            String hint = switch (field) {
                case "client" -> actual.equalsIgnoreCase("Ana") ? "" : "Escribí Ana en Cliente.";
                case "count" -> actual.equals("4") ? "" : "Indicá 4 almuerzos en Cantidad.";
                default -> actual.equals("12:30") ? "" : "Poné las 12:30 en Hora de entrega.";
            };
            if (!hint.isEmpty()) {
                input.focus();
                return hint + " Luego decí «revisa» o «completa el pedido».";
            }
        }
        page.locator("#done").evaluate("element => element.hidden = false");
        return "¡Todo correcto! Ana, cuatro almuerzos a las doce y media. Es una práctica, no se envió nada.";
    }

    @Override public void close() {
        if (engine != null) engine.close();
    }
}
