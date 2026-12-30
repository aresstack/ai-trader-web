package demo.ui.fx.research.finder;

import com.aresstack.aitrader.domain.finder.FinderKind;
import demo.ui.fx.informer.FinderDefaults;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FinderChoicesTest {
    @TempDir Path folder;

    @Test void theIssuerIsKeptAndStartsWithTheSavedCriterion() {
        FinderDefaults.get().install(folder.resolve("finder-defaults.json"));
        Path file = folder.resolve("finder").resolve("choices.json");
        FinderChoices choices = new FinderChoices(file, Runnable::run);
        assertEquals("", choices.issuer());
        FinderDefaults.get().save(FinderKind.WARRANTS, "", Map.of("ID_GROUP_ISSUER", "4711"), "Morgan Stanley");
        assertEquals("4711", choices.issuer());

        choices.issuer("Demo Bank");
        assertEquals("Demo Bank", new FinderChoices(file, Runnable::run).issuer());
        // "Alle" is a choice too, not the absence of one.
        choices.issuer("");
        assertEquals("", new FinderChoices(file, Runnable::run).issuer());
        FinderDefaults.get().clearAll();
    }
}
