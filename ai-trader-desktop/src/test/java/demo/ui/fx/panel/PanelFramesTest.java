package demo.ui.fx.panel;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The frames with the chain hand on everything a window says about itself; what they forget, the title bar would never show. */
class PanelFramesTest {
    @Test void nothingAWindowSaysIsLostInItsFrame() {
        assertEquals(Set.of(), missing(ListPanelFrame.class, List.of()));
        // Only the frame itself asks whether the last state may stay on screen and who asks for a security: it covers the window otherwise.
        assertEquals(Set.of(), missing(InstrumentPanelFrame.class, List.of("showsLastState", "asksForInstrument")));
    }

    private static Set<String> missing(Class<?> frame, List<String> withoutUse) {
        Set<String> missing = new TreeSet<>();
        for (var method : WorkspacePanel.class.getDeclaredMethods()) {
            boolean there = Arrays.stream(frame.getDeclaredMethods()).anyMatch(own -> own.getName().equals(method.getName()) && Arrays.equals(own.getParameterTypes(), method.getParameterTypes()));
            if (!there && !method.isSynthetic() && !withoutUse.contains(method.getName())) missing.add(method.getName());
        }
        return missing;
    }
}
