package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.pattern.PatternKind;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Pattern icons come from plain SVG files: paths only, paints from the path or the root. */
class PatternIconsTest {
    @Test void pathsAndPaintsAreReadFromThePathOrTheRoot() {
        PatternIcons.Icon icon = PatternIcons.parse("""
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round">
                  <path d="M3 20 L8 4 L12 12 L16 4 L21 20"/>
                  <path d="M10 10 h4 v4 h-4 z" fill="#ffcc00" stroke="none"/>
                  <path fill='currentColor' d='M2 2 h2 v2 h-2 z' stroke-width="0"/>
                </svg>""").orElseThrow();
        assertEquals(3, icon.parts().size());
        PatternIcons.Part line = icon.parts().get(0);
        assertEquals("M3 20 L8 4 L12 12 L16 4 L21 20", line.data());
        assertEquals(Color.TRANSPARENT, line.fill());
        assertNull(line.stroke(), "currentColor follows the direction colour");
        assertEquals(2, line.width());
        assertTrue(line.round());
        PatternIcons.Part body = icon.parts().get(1);
        assertEquals(Color.web("#ffcc00"), body.fill());
        assertEquals(Color.TRANSPARENT, body.stroke());
        assertNull(icon.parts().get(2).fill());
        assertEquals(0, icon.parts().get(2).width());
    }

    @Test void aFileWithoutPathsOrAMissingFileIsNoIcon() {
        assertTrue(PatternIcons.parse("<svg viewBox=\"0 0 24 24\"><circle cx=\"12\" cy=\"12\" r=\"4\"/></svg>").isEmpty());
        assertTrue(PatternIcons.parse("").isEmpty());
        // Every pattern either has a readable icon or none; none must break the chart.
        for (PatternKind kind : PatternKind.values()) assertNotNull(PatternIcons.of(kind));
    }
}
