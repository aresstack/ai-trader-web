package demo.ui.fx;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The list of the classes a start uses may lag behind the program, but not so far that it is of no use. */
class ClassesAheadTest {
    @Test void theListStillFitsTheProgram() throws Exception {
        List<String> own = ClassesAhead.names().stream().filter(name -> name.startsWith("demo.ui.fx.") || name.startsWith("com.aresstack.")).toList();
        assertTrue(own.size() > 2000, "only " + own.size() + " classes of the program are read ahead");
        List<String> gone = own.stream().filter(name -> !exists(name)).toList();
        assertTrue(gone.size() * 3 < own.size(), gone.size() + " of " + own.size() + " are gone or renamed, such as " + gone.stream().limit(3).toList()
                + ". Make the list anew: gradlew :ai-trader-desktop:startClasses");
    }

    @Test void whatIsWrittenShortIsReadInFull() throws Exception {
        List<String> names = ClassesAhead.names();
        assertTrue(names.contains("demo.ui.fx.AiTraderDesktop") && names.contains("demo.ui.fx.shell.PanelHost") && names.contains("javafx.scene.Node"));
        assertEquals(List.of(), names.stream().filter(name -> name.startsWith(".") || name.isBlank()).toList());
    }

    private static boolean exists(String name) {
        return ClassesAheadTest.class.getClassLoader().getResource(name.replace('.', '/') + ".class") != null;
    }
}
