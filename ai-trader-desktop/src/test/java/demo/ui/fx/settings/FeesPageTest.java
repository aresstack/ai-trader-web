package demo.ui.fx.settings;

import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.OwnConditions;
import demo.ui.fx.Theme;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.KeyPage;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The page "Gebühren" as it is used: what the usual orders cost, at once with what the user pays differently. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class FeesPageTest extends PagesOnScreen {
    private final List<String> opened = new ArrayList<>();

    private void open(boolean demo, String today) throws Exception {
        KeyPage.openWith(opened::add);
        Clock clock = Clock.fixed(Instant.parse(today + "T12:00:00Z"), ZoneId.of("Europe/Berlin"));
        dialog = onFx(() -> {
            var built = new SettingsWindow(() -> stores.pages().fees(stores.fees, clock, demo).create()).build(null, "fees", LARGE);
            built.show();
            return built;
        });
        settle();
    }

    @AfterEach void linksOpenAsUsual() {
        KeyPage.openWith(null);
    }

    /** What stands in the three columns of a line. */
    private List<String> line(String order) throws Exception {
        return onFx(() -> List.of(0, 1, 2).stream().map(column -> this.<Label>control("fees-" + order + "-" + column).getText()).toList());
    }

    @Test void theUsualOrdersStandThereAndFollowTheAmount() throws Exception {
        open(false, "2026-12-30");
        act(() -> this.<Spinner<Integer>>control("fees-amount").getValueFactory().setValue(2000));
        assertEquals(List.of("0,00 €", "0,00 €", "0,0 %"), line("partners_warrant"));
        assertEquals(List.of("9,90 €", "19,80 €", "1,0 %"), line("other_warrant"));
        assertEquals(List.of("9,90 €", "19,80 €", "1,0 %"), line("knock_out"));
        assertEquals(List.of("12,40 €", "24,80 €", "1,2 %"), line("share_at_exchange"));
        assertEquals(List.of("ab 12,90 €", "ab 25,80 €", "ab 1,3 %"), line("share_abroad"));
        picture("settings-fees-metal");
        act(() -> ThemeManager.get().preview(Theme.DARK));
        picture("settings-fees-dark");
        act(() -> this.<Spinner<Integer>>control("fees-amount").getValueFactory().setValue(500));
        assertEquals(List.of("9,90 €", "19,80 €", "4,0 %"), line("partners_warrant"), "free only from 1,000 euro on");
        List<String> texts = texts(0);
        assertTrue(texts.stream().anyMatch(text -> text.contains("gültig ab 15.07.2026. Zuletzt verglichen am 30.12.2026.")), texts.toString());
        assertTrue(texts.stream().noneMatch(text -> text.contains("lange her")), texts.toString());
    }

    @Test void whatIsPaidDifferentlyCountsAtOnceAndIsStoredWithTheSettings() throws Exception {
        open(false, "2026-12-30");
        act(() -> {
            this.<Spinner<Integer>>control("fees-amount").getValueFactory().setValue(2000);
            this.<CheckBox>control("fees-discounted").setSelected(true);
        });
        assertEquals("8,42 €", line("other_warrant").getFirst(), "15 percent less to begin with");
        assertEquals("9,90 €", line("knock_out").getFirst(), "never less for knock-outs");
        assertEquals(OwnConditions.NONE, stores.fees.conditions(), "stored only on saving");
        act(() -> {
            this.<CheckBox>control("fees-discounted").setSelected(false);
            this.<CheckBox>control("fees-flat").setSelected(true);
            this.<DatePicker>control("fees-until").setValue(LocalDate.of(2027, 6, 30));
        });
        assertEquals("3,90 €", line("other_warrant").getFirst());
        assertEquals("6,40 €", line("share_at_exchange").getFirst(), "what the exchange takes stays");
        act(() -> this.<TextField>control("fees-price").setText("viel"));
        String said = onFx(() -> this.<Label>control("settings-message").getText());
        assertTrue(said.startsWith("Der feste Preis je Order ist kein Betrag."), said);
        act(() -> this.<TextField>control("fees-price").setText("4,20"));
        act(() -> button("Speichern").fire());
        assertFalse(onFx(dialog::isShowing));
        assertEquals(new OwnConditions(null, new BigDecimal("4.20"), LocalDate.of(2027, 6, 30)), stores.fees.conditions());

        open(false, "2026-12-30");
        onFx(() -> {
            assertFalse(this.<CheckBox>control("fees-discounted").isSelected());
            assertTrue(this.<Spinner<Integer>>control("fees-discount").isDisabled());
            assertTrue(this.<CheckBox>control("fees-flat").isSelected());
            assertEquals("4,20", this.<TextField>control("fees-price").getText());
            assertEquals(LocalDate.of(2027, 6, 30), this.<DatePicker>control("fees-until").getValue());
            return null;
        });
        assertEquals("4,20 €", line("other_warrant").getFirst());
    }

    @Test void rulesOfTheUsersOwnCountUntilTheListIsTakenAgain() throws Exception {
        FeeTariff list = stores.fees.published();
        List<FeeRule> direct = list.rules().stream().filter(rule -> rule.id().equals("direkt")).toList();
        stores.fees.save(new FeeTariff("Eigene Regeln vom 30.12.2026", list.zone(), direct, "Eigene Regeln vom 30.12.2026", true));
        open(false, "2026-12-30");
        act(() -> this.<Spinner<Integer>>control("fees-amount").getValueFactory().setValue(2000));
        assertEquals("9,90 €", line("partners_warrant").getFirst(), "the user's rules know no partners");
        assertEquals(List.of("unbekannt", "–", "–"), line("share_at_exchange"));
        assertTrue(texts(0).stream().anyMatch(text -> text.startsWith("Es gelten deine eigenen Regeln.")));
        assertTrue(onFx(() -> this.<CheckBox>control("fees-flat").isDisabled()));
        act(() -> this.<Button>control("fees-back").fire());
        assertEquals("0,00 €", line("partners_warrant").getFirst());
        assertNull(onFx(() -> find("fees-back")));
        assertFalse(onFx(() -> this.<CheckBox>control("fees-flat").isDisabled()));
        assertEquals(list, stores.fees.load(TradingMode.LIVE));
    }

    @Test void theBankIsOneClickAwayAndAnOldListSaysSo() throws Exception {
        open(false, "2028-01-15");
        assertTrue(texts(0).stream().anyMatch(text -> text.endsWith("Das ist lange her. Schau nach, ob comdirect die Preise geändert hat.")), texts(0).toString());
        act(() -> below(nav().chosen().view(), Hyperlink.class).forEach(Hyperlink::fire));
        assertEquals(2, opened.size());
        assertTrue(opened.stream().allMatch(address -> address.startsWith("https://www.comdirect.de/")), opened.toString());
    }

    @Test void theDemoShowsTheRealFeesAndChangesNothing() throws Exception {
        open(true, "2026-12-30");
        assertNotNull(onFx(() -> find("fees-usual")));
        assertTrue(texts(0).stream().anyMatch(text -> text.startsWith("Im Demo-Modus rechnen die Fenster mit erfundenen Gebühren.")));
        for (String id : List.of("fees-discounted", "fees-flat", "fees-rules")) assertNull(onFx(() -> find(id)), id);
        act(() -> button("Speichern").fire());
        assertEquals(OwnConditions.NONE, stores.fees.conditions());
    }
}
