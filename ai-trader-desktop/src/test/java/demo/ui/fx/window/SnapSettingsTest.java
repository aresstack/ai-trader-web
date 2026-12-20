package demo.ui.fx.window;

import com.aresstack.aitrader.application.workspace.SnapLayout;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SnapSettingsTest {
    @Test void rememberDefaultCustomGridAndPerPerspectiveChoice(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("snap-layout.json");
        SnapSettings settings = SnapSettings.get();
        settings.install(file);
        try {
            assertEquals("grid-2x2", settings.layoutFor("market").id(), "two by two unless chosen otherwise");
            assertEquals(8, settings.layouts().size(), "seven presets and the custom grid");
            assertEquals(0, settings.gap(), "snapped windows touch unless a gap is set");
            settings.setDefault("columns-3", 3, 4, 6);
            settings.setLayoutFor("analysis", SnapLayout.CUSTOM_ID);
            assertEquals("columns-3", settings.layoutFor("market").id());
            assertEquals(12, settings.layoutFor("analysis").zones().size(), "the custom grid is three by four");
            assertTrue(Files.readString(file).contains("\"analysis\" : \"custom\""));
            settings.install(file);
            assertEquals("columns-3", settings.defaultLayoutId());
            assertEquals(3, settings.customRows());
            assertEquals(4, settings.customColumns());
            assertEquals(6, settings.gap(), "the gap is stored");
            settings.setDefault("columns-3", 3, 4, 99);
            assertEquals(SnapSettings.MAX_GAP, settings.gap(), "capped");
            assertEquals(SnapLayout.CUSTOM_ID, settings.layoutIdFor("analysis"));
            settings.setLayoutFor("analysis", null);
            assertEquals("columns-3", settings.layoutIdFor("analysis"), "without an own choice the default applies");
            Files.writeString(file, "broken");
            settings.install(file);
            assertEquals("grid-2x2", settings.defaultLayoutId(), "an unreadable file means the defaults");
        } finally {
            settings.install(directory.resolve("unused.json"));
        }
    }
}
