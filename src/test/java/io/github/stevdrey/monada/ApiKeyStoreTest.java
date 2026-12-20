package io.github.stevdrey.monada;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class ApiKeyStoreTest {
    @TempDir Path home;

    private Path directory() { return home.resolve("profile"); }
    private Path file() { return directory().resolve("monada-secrets.properties"); }
    private ApiKeyStore store(String env) {
        return new ApiKeyStore(directory(), variable -> {
            assertEquals("OPENAI_API_KEY", variable);
            return env;
        });
    }

    @Test void environmentBypassesEvenAnUnreadableFileAndNeverWrites() throws Exception {
        var keys = store("  env-fixture  ");
        assertEquals("env-fixture", keys.resolve("typed-fixture"));
        assertFalse(Files.exists(directory()));
        Files.createDirectories(file());
        assertEquals("env-fixture", keys.resolve(""));
        assertTrue(Files.isDirectory(file()));
    }

    @Test void fileTakesPrecedenceOverTypedInputAndRemainsUnchanged() throws Exception {
        Files.createDirectory(directory());
        String content = "# Keep this comment\nOPENAI_API_KEY=file-fixture\n";
        Files.writeString(file(), content);
        assertEquals("file-fixture", store(" \t").resolve("typed-fixture"));
        assertEquals("env-fixture", store("env-fixture").resolve(""));
        assertEquals(content, Files.readString(file()));
    }

    @Test void promptIsReadOnlyAndManualEntrySurvivesRestart() throws Exception {
        var keys = store(null);
        assertEquals("", keys.resolve(""));
        assertEquals("", keys.resolve("  "));
        assertFalse(Files.exists(directory()));
        assertEquals("manual-fixture", keys.resolve(" manual-fixture "));
        assertEquals("manual-fixture", store(null).resolve(""));
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file())));
        try (var files = Files.list(directory())) {
            assertEquals(1, files.count());
        }
    }

    @Test void missingOrBlankPropertyAllowsEntryAndKeepsOtherSettings() throws Exception {
        Files.createDirectory(directory());
        for (String contents : new String[]{"", "OPENAI_API_KEY=   \n", "other=keep\n"}) {
            Files.writeString(file(), contents);
            var keys = store(null);
            assertEquals("", keys.resolve(""));
            assertEquals("fixture", keys.resolve("fixture"));
            assertEquals("fixture", store(null).resolve(""));
        }
        Properties settings = new Properties();
        try (var stream = Files.newInputStream(file())) { settings.load(stream); }
        assertEquals("keep",settings.getProperty("other"));
    }

    @Test void invalidInputCannotCreateAnExtraProperty() {
        var keys = store(null);
        assertThrows(IllegalArgumentException.class, () -> keys.resolve("fixture\nother=value"));
        assertFalse(Files.exists(file()));
    }

    @Test void malformedConfigIsNotOverwritten() throws Exception {
        Files.createDirectory(directory());
        Files.writeString(file(), "OPENAI_API_KEY=\\uZZZZ");
        assertThrows(IOException.class, () -> store(null).resolve("typed-fixture"));
        assertEquals("OPENAI_API_KEY=\\uZZZZ", Files.readString(file()));
    }

    @Test void symbolicLinksAreNeitherReadNorReplaced() throws Exception {
        Files.createDirectory(directory());
        Path target = Files.writeString(home.resolve("target"), "OPENAI_API_KEY=file-fixture");
        Files.createSymbolicLink(file(),target);
        assertThrows(IOException.class, () -> store(null).resolve("typed-fixture"));
        assertTrue(Files.isSymbolicLink(file()));
        assertEquals("OPENAI_API_KEY=file-fixture", Files.readString(target));
    }
}
