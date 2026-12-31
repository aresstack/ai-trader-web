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
        // Whether the last state may stay on screen and whether the window asks for a security, only the frame itself wants to know: it covers the window otherwise.
        assertEquals(Set.of(), missing(InstrumentPanelFrame.class, List.of("asksForInstrument", "showsLastState")));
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
