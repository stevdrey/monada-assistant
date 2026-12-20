package io.github.stevdrey.monada;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

enum Mascot {
    ROKO("Roko", "Lobo"),
    MUNA("Muna", "Gata");

    final String displayName;
    final String animal;

    Mascot(String displayName, String animal) {
        this.displayName = displayName;
        this.animal = animal;
    }

    static Mascot load(Path file) {
        try {
            return valueOf(Files.readString(file).strip());
        } catch (IOException | IllegalArgumentException unavailable) {
            return ROKO;
        }
    }

    void save(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, name());
    }
}
