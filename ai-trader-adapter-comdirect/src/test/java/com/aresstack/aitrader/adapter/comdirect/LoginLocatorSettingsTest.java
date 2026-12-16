package com.aresstack.aitrader.adapter.comdirect;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import java.util.prefs.Preferences;
import static org.junit.jupiter.api.Assertions.*;

class LoginLocatorSettingsTest {
    @Test void defaultsOverridesAndReset() throws Exception {
        Preferences node = Preferences.userRoot().node("com/aresstack/aitrader/test/" + UUID.randomUUID());
        try {
            var settings = new LoginLocatorSettings(node);
            var defaults = LoginLocators.defaults();
            assertEquals(defaults, settings.load());
            var custom = new LoginLocators(defaults.form(), "#custom-user", defaults.pin(),
                    defaults.submit(), "#decline");
            settings.save(custom);
            assertEquals(custom, new LoginLocatorSettings(node).load());
            settings.save(defaults);
            assertEquals(defaults, settings.load());
            assertEquals(0, node.keys().length);
        } finally { node.removeNode(); }
    }
}
