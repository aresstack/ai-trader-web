package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.insider.InsiderChoice;
import com.aresstack.aitrader.application.insider.InsiderColumn;
import com.aresstack.aitrader.application.insider.InsiderPeriod;
import com.aresstack.aitrader.application.list.ListOrder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** How the user looks at the deals of insiders outlives the program; a file nobody can read changes nothing for him. */
class InsiderSettingsTest {
    @TempDir Path folder;

    @Test void whatTheUserChoseIsThereAfterARestart() {
        InsiderSettings first = new InsiderSettings(folder, Runnable::run);
        assertEquals(InsiderSettings.View.USUAL, first.view(), "90 days, purchases and sales, the newest first");
        InsiderSettings.View wanted = first.view().period(InsiderPeriod.YEAR).choice(InsiderChoice.PURCHASES).order(new ListOrder<>(InsiderColumn.VALUE, true));
        first.view(wanted);
        assertEquals(wanted, new InsiderSettings(folder, Runnable::run).view());
    }

    @Test void whatCannotBeReadIsReplacedByTheUsual() throws Exception {
        new InsiderSettings(folder, Runnable::run).view(InsiderSettings.View.USUAL.period(InsiderPeriod.MONTH));
        Path file = folder.resolve("insiders.json");
        Files.writeString(file, Files.readString(file).replace("TRADES", "SOMETHING"));
        assertEquals(InsiderSettings.View.USUAL.period(InsiderPeriod.MONTH), new InsiderSettings(folder, Runnable::run).view(), "one unknown word spoils only itself");
        Files.writeString(file, "{ kaputt");
        assertEquals(InsiderSettings.View.USUAL, new InsiderSettings(folder, Runnable::run).view());
    }
}
