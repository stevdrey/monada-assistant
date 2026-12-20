package io.github.stevdrey.monada;

import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static io.github.stevdrey.monada.Command.Action.*;

class BlenderLessonTest {
    @Test void noImplicitLaunchOrUnrelatedActions() throws Exception {
        try (var lesson = new BlenderLesson()) {
            assertTrue(lesson.run(PLANE_NEXT).contains("Primero"));
            assertTrue(lesson.run(PLANE_REPEAT).contains("Primero"));
            assertThrows(IllegalArgumentException.class, () -> lesson.run(SEARCH));
        }
    }

    @Test @EnabledIfSystemProperty(named="integration", matches="true")
    void buildsAndReopensTheReferenceModel() throws Exception {
        assumeTrue(Files.isExecutable(Path.of("/usr/bin/blender")));
        var builder = Sound.process("/usr/bin/blender","-b","--factory-startup","--disable-autoexec",
                "-noaudio","--python-exit-code","1","--python","src/test/python/test_airplane.py");
        builder.environment().put("ALSOFT_DRIVERS","null");
        var process = builder.redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(35,TimeUnit.SECONDS));
            var log = new String(process.getInputStream().readAllBytes());
            assertEquals(0, process.exitValue(), log);
            assertTrue(log.contains("Airplane lesson and reference file verified"));
        } finally {
            process.destroyForcibly();
        }
    }
}
