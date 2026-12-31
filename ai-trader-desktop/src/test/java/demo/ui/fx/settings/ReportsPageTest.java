package demo.ui.fx.settings;

import com.aresstack.aitrader.application.daily.DailySettings;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The daily reports in the settings: nothing comes or costs anything before the user has said so. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ReportsPageTest extends PagesOnScreen {
    @Test void nothingComesByItselfUntilItIsTurnedOnAndThePriceIsSaidBefore() throws Exception {
        open();
        ComboBox<DailySettings.Automatic> automatic = control("daily-automatic");
        Hyperlink cost = control("daily-cost");
        ComboBox<LocalTime> morning = control("daily-time-morgen");
        CheckBox evening = control("daily-on-abend");
        act(() -> {
            assertEquals(List.of("Aus", "Aus Daten, kostenlos", "Von den Beratern geschrieben"), automatic.getItems().stream().map(automatic.getConverter()::toString).toList());
            assertEquals(DailySettings.Automatic.OFF, automatic.getValue());
            for (DailyKind kind : DailyKind.values()) assertTrue(control("daily-on-" + kind.id()).isDisabled() && control("daily-time-" + kind.id()).isDisabled(), kind.title());
            assertEquals("07:30 Uhr", morning.getConverter().toString(morning.getValue()));
            assertEquals("keine", this.<Label>control("daily-free").getText(), "what is off costs nothing");
            automatic.setValue(DailySettings.Automatic.DATA);
            assertFalse(cost.isVisible() || evening.isDisabled() || morning.isDisabled());
            automatic.setValue(DailySettings.Automatic.ADVISORS);
        });
        for (long end = System.nanoTime() + 60_000_000_000L; onFx(() -> cost.getText().isEmpty()) && System.nanoTime() < end; ) Thread.sleep(20);
        act(() -> {
            assertTrue(cost.isVisible());
            assertEquals("höchstens 0,8 US-Cent", cost.getText().replace('\u00A0', ' '));
            evening.setSelected(false);
            assertTrue(control("daily-time-abend").isDisabled());
        });
        picture("settings-daily");
        assertEquals(DailySettings.standard(), stores.daily.current(), "kept only on saving");
        act(cost::fire);
        assertEquals("advisors", onFx(() -> nav().chosen().id()), "where the limit of the day is set");
        act(() -> button("Speichern").fire());
        DailySettings saved = new SettingsFixture(directory).daily.current();
        assertEquals(DailySettings.Automatic.ADVISORS, saved.automatic());
        assertFalse(saved.slot(DailyKind.EVENING).on());
        assertTrue(saved.slot(DailyKind.MORNING).on());
    }

    private void open() throws Exception {
        dialog = onFx(() -> {
            var built = new SettingsWindow(stores.pages()::create).build(null, "daily", LARGE);
            built.show();
            return built;
        });
        settle();
    }
}
