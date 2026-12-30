package demo.ui.fx.ui;

import com.aresstack.aitrader.application.impact.IndustryGroup;
import com.aresstack.aitrader.application.impact.IndustryGroups;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndustryIconsTest {
    @Test void everyIndustryHasASignOfItsOwn() {
        Map<String, String> owners = new HashMap<>();
        for (IndustryGroup group : IndustryGroups.bundled().all()) {
            assertTrue(IndustryIcons.known(group), group.label() + " has a sign");
            assertNull(owners.put(IndustryIcons.of(group), group.label()), group.label() + " shares its sign with another one");
        }
    }
}
