package io.github.stevdrey.monada;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.stevdrey.monada.Command.Action.*;

class CommandTest {
    @Test void localCommands() {
        assertEquals(CALCULATOR,Command.parse("Abrí la calculadora, por favor.").action());
        assertEquals(DISK,Command.parse("Ejecuta df").action());
        assertEquals(LESSON,Command.parse("Iniciar tutorial").action());
        assertEquals(CHECK,Command.parse("¿Qué falta?").action());
        assertEquals(READ_TITLE,Command.parse("lee el título").action());
        assertEquals(DEMONSTRATE,Command.parse("Hazlo por mí").action());
    }
    @Test void noShell() {
        assertEquals(ANSWER,Command.parse("abre la calculadora && id").action());
        assertEquals(ANSWER,Command.parse("ejecuta cat /etc/passwd").action());
        assertEquals(ANSWER,Command.parse("nota a\nb").action());
        assertEquals(ANSWER,Command.parse("busca " + "x".repeat(500)).action());
        assertThrows(IllegalArgumentException.class, () -> new Command(DISK, "argument"));
        assertThrows(IllegalArgumentException.class, () -> new Command(NOTE, ""));
        assertThrows(IllegalArgumentException.class, () -> new Command(SEARCH, "a\u202Eb"));
    }
    @Test void preservesUnicodeAndPunctuation() {
        assertEquals(new Command(NOTE, "Café $HOME; 4,50"), Command.parse("Anotá Café $HOME; 4,50"));
        assertEquals(new Command(SEARCH,"Árbol & río?"), Command.parse("Busca en Google Árbol & río?"));
    }
}
