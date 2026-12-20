package io.github.stevdrey.monada;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Properties;
import java.util.function.Function;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

final class ApiKeyStore {
    private static final String KEY = "OPENAI_API_KEY";
    private final Path file;
    private final Function<String, String> environment;

    ApiKeyStore(Path directory, Function<String, String> environment) {
        this.file = directory.resolve("monada-secrets.properties");
        this.environment = environment;
    }

    // An empty submission checks the configured sources without creating anything.
    String resolve(String submitted) throws IOException {
        String fromEnvironment = environment.apply(KEY);
        if (fromEnvironment != null && !fromEnvironment.isBlank()) return fromEnvironment.strip();

        Properties settings = read();
        String saved = settings.getProperty(KEY, "").strip();
        if (!saved.isEmpty()) return saved;

        String entered = submitted.strip();
        if (entered.isEmpty()) return "";
        if (entered.length() > 4096 || entered.chars().anyMatch(c -> c < 33 || c > 126)) {
            throw new IllegalArgumentException("Invalid API key format");
        }
        settings.setProperty(KEY, entered);
        save(settings);
        return entered;
    }

    private Properties read() throws IOException {
        if (Files.isSymbolicLink(file.getParent())) throw new IOException("Unexpected configuration link");
        var settings = new Properties();
        try {
            var attributes = Files.readAttributes(file, BasicFileAttributes.class, NOFOLLOW_LINKS);
            if (!attributes.isRegularFile() || attributes.size() > 16384) {
                throw new IOException("Invalid credentials file");
            }
            try (var input = Files.newInputStream(file, NOFOLLOW_LINKS)) {
                settings.load(input);
            }
        } catch (NoSuchFileException missing) {
            return new Properties();
        } catch (IllegalArgumentException malformed) {
            throw new IOException("Invalid credentials file");
        }
        return settings;
    }

    private void save(Properties settings) throws IOException {
        Path directory = file.getParent();
        Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(
                PosixFilePermissions.fromString("rwx------")));
        Path temporary = Files.createTempFile(directory, file.getFileName() + ".", ".tmp",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            try (var output = Files.newOutputStream(temporary, NOFOLLOW_LINKS)) {
                settings.store(output, "Monada Assistant - private credentials");
            }
            Files.move(temporary, file, ATOMIC_MOVE, REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
