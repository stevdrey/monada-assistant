package io.github.stevdrey.monada;

import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static io.github.stevdrey.monada.Command.Action.*;

class BlenderLessonTest {
    @Test void viewAndLevelSelectionNeverLaunchBlender() {
        try (var room = new FlightClass()) {
            assertFalse(room.active());
            assertTrue(room.snapshot().isCompletedExceptionally());
            for (var action : new Command.Action[]{
                    CLASS_BEGINNER,CLASS_INTERMEDIATE,CLASS_EXPERT,CLASS_SOLO}) {
                assertTrue(room.control(action, cue -> fail()).contains("Pedí"));
                assertFalse(room.active());
            }
        }
    }

    @Test void noImplicitLaunchOrUnrelatedActions() throws Exception {
        try (var lesson = new BlenderLesson()) {
            assertTrue(lesson.run(PLANE_NEXT).contains("Primero"));
            assertTrue(lesson.run(PLANE_REPEAT).contains("Primero"));
            assertThrows(IllegalArgumentException.class, () -> lesson.run(SEARCH));
        }
    }

    @Test @EnabledIfSystemProperty(named="integration", matches="true")
    void buildsAndReopensTheReferenceModel() throws Exception {
        verifyBlender("test_airplane.py", "Airplane lesson and reference file verified");
    }

    @Test @EnabledIfSystemProperty(named="integration", matches="true")
    void studentBuildsThePlaneInAnEmptyScene() throws Exception {
        verifyBlender("test_flight_class.py", "Flight class practice verified");
    }

    private void verifyBlender(String script, String expected) throws Exception {
        assumeTrue(Files.isExecutable(Path.of("/usr/bin/blender")));
        var builder = Sound.process("/usr/bin/blender","-b","--factory-startup","--disable-autoexec",
                "-noaudio","--python-exit-code","1","--python","src/test/python/" + script);
        builder.environment().put("ALSOFT_DRIVERS","null");
        var process = builder.redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(35,TimeUnit.SECONDS));
            var log = new String(process.getInputStream().readAllBytes());
            assertEquals(0, process.exitValue(), log);
            assertTrue(log.contains(expected));
        } finally {
            process.destroyForcibly();
        }
    }
}
