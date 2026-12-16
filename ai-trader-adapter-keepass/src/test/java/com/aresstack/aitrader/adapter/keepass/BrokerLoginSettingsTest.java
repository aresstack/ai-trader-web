package com.aresstack.aitrader.adapter.keepass;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import java.util.prefs.Preferences;
import static org.junit.jupiter.api.Assertions.*;

class BrokerLoginSettingsTest {
    @Test void enablesHeadlessOnlyWithAutomaticLogin() throws Exception {
        Preferences node = Preferences.userRoot().node("com/aresstack/aitrader/test/" + UUID.randomUUID());
        try {
            var settings = new BrokerLoginSettings(node);
            assertFalse(settings.headless());
            settings.save(true, "Synthetic entry", true);
            assertTrue(new BrokerLoginSettings(node).headless());
            settings.save(false, "Synthetic entry", true);
            assertFalse(settings.headless());
            settings.save(true, "Synthetic entry", false);
            assertFalse(settings.headless());
        } finally {
            node.removeNode();
        }
    }
}