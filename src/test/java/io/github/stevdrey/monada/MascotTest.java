package io.github.stevdrey.monada;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertEquals;

class MascotTest {
    @Test void unknownOrMissingChoiceFallsBackToRoko(@TempDir Path home) throws Exception {
        var file = home.resolve("mascot");
        assertEquals(Mascot.ROKO, Mascot.load(file));
        Files.writeString(file, "unrecognized");
        assertEquals(Mascot.ROKO, Mascot.load(file));
    }
}
