package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings;
import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.analysis.pattern.PatternTolerance;
import com.aresstack.aitrader.analysis.reference.AnalysisLayer;
import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframePreferences;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.product.ProductReminders;
import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.shortcut.KeyChord;
import com.aresstack.aitrader.application.shortcut.ShortcutAction;
import com.aresstack.aitrader.application.workspace.SnapLayout;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.informer.FinderDefaults;
import demo.ui.fx.notify.NoticeSettings;
import demo.ui.fx.present.AdvisorRights;
import demo.ui.fx.research.evidence.StrictnessChoice;
import demo.ui.fx.setup.access.KeePassAccess;
import demo.ui.fx.shell.SearchFieldWidth;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.timeframe.TimeframeSettings;
import demo.ui.fx.ui.TooltipDelay;
import demo.ui.fx.window.SnapSettings;
import javafx.application.Platform;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The settings window as it is used: tabs on the left, one design for every page, every setting stored and found again. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SettingsWindowTest {
    static {
        MemoryPreferences.use();
    }

    private static final Rectangle2D LARGE = new Rectangle2D(0, 0, 1920, 1040);
    /** A laptop with 1366 × 768 pixels at a scale of 150 %, less the task bar. */
    private static final Rectangle2D SMALL = new Rectangle2D(0, 0, 910, 472);

    @TempDir Path directory;
    private SettingsFixture stores;
    private Dialog<Void> dialog;

    @BeforeAll static void startToolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @BeforeEach void freshStores() throws Exception {
        MemoryPreferences.forget();
        stores = onFx(() -> new SettingsFixture(directory));
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            if (dialog != null && dialog.isShowing()) dialog.close();
            ThemeManager.get().preview(Theme.METAL);
            PatternRules.use(PatternSettings.defaults());
            return null;
        });
    }

    /** Whoever moves or adds a setting: this is the list of what the window offers, and where. */
    @Test void everySettingHasItsPlace() throws Exception {
        onFx(() -> stores.profiles.create("Trend", List.of()));
        open(null, LARGE);
        assertEquals(List.of("Allgemein", "Darstellung", "Chart", "Muster", "Handelsplatz", "Mein Handel", "Informer und Finder", "Ton",
                "Meldungen", "Berater", "Tastenkombinationen", "Zugänge", "Anmeldung", "Sicherung"), pages().stream().map(SettingsPage::title).toList());
        Map<String, List<String>> expected = new LinkedHashMap<>();
        expected.put("general", List.of("search-field-grows", "tooltip-delay"));
        expected.put("appearance", List.of("theme", "snap-layout", "snap-rows", "snap-columns", "snap-gap"));
        List<String> chart = new ArrayList<>(List.of("default-indicator-profile", "timeframe-reset"));
        for (Timeframe timeframe : Timeframe.values()) {
            chart.add("timeframe-enabled-" + timeframe.name());
            chart.add("timeframe-colour-" + timeframe.name());
        }
        expected.put("chart", chart);
        List<String> patterns = new ArrayList<>(List.of("pattern-strictness", "pattern-own-none"));
        for (PatternTolerance tolerance : PatternTolerance.values()) patterns.add("pattern-" + tolerance.id());
        expected.put("patterns", patterns);
        expected.put("venue", List.of("preferred-exchange", "chart-venue-preselect", "chart-exchanges"));
        expected.put("trader", List.of("trader-markets", "trader-horizon", "trader-products", "trader-preferred", "trader-loss",
                "trader-stake", "trader-rising", "trader-experience"));
        expected.put("research", List.of("informer-days", "finder-defaults-none"));
        expected.put("sound", List.of("sound-device"));
        expected.put("notices", List.of("notice-sound", "notice-repeat", "notice-speak", "notice-advisor", "notice-system", "notice-quiet",
                "notice-quiet-from", "notice-quiet-until", "product-expiry", "product-decay", "product-barrier", "product-report", "product-quotes"));
        expected.put("advisors", List.of("advisor-erase-drawings", "background-on", "background-cents"));
        List<String> keys = new ArrayList<>(List.of("shortcut-reset-all"));
        for (ShortcutAction action : DeskShortcuts.catalog()) keys.add("shortcut-" + action.id().replace('.', '-'));
        expected.put("shortcuts", keys);
        List<String> accesses = new ArrayList<>();
        for (String access : List.of("keepass", "comdirect", "finnhub", "marketaux", "finviz", "sec-filings", "argos", "models", "credit")) {
            accesses.addAll(List.of("access-" + access, "access-" + access + "-state", "access-" + access + "-act"));
        }
        expected.put("access", accesses);
        expected.put("login", List.of("login-automatic", "keepass-entry", "browser-choice", "login-headless", "keep-alive", "keep-alive-minutes",
                "locator-form", "locator-username", "locator-pin", "locator-submit", "locator-cookie", "locator-reset"));
        expected.put("backup", List.of("backup-daily", "backup-folder", "backup-change", "backup-last", "backup-now",
                "backup-states", "backup-look", "backup-file", "backup-take"));
        assertEquals(new ArrayList<>(expected.keySet()), pages().stream().map(SettingsPage::id).toList());
        for (SettingsPage page : pages()) {
            choose(page.id());
            for (int sheet = 0; sheet < page.sheets().size(); sheet++) {
                select(page, sheet);
                onFx(() -> {
                    dialog.getDialogPane().applyCss();
                    return null;
                });
            }
            for (String id : expected.get(page.id())) assertNotNull(find(id), page.title() + " offers " + id);
        }
    }

    /**
     * The same scroll container on every page: vertical only, shown only where the window is too low, everything
     * reachable, nothing cut off at the side.
     */
    @Test void everyPageScrollsVerticallyAndOnlyWhenTheWindowIsTooLow() throws Exception {
        SnapSettings.get().setDefault("grid-3x3", 3, 3, 4);
        FinderDefaults.get().save(FinderKind.WARRANTS, "", Map.of("Emittent", "Morgan Stanley", "Restlaufzeit ab", "3 Monate",
                "Basispreis ab", "100", "Basispreis bis", "200"));
        for (Rectangle2D screen : List.of(LARGE, SMALL)) {
            open(null, screen);
            assertTrue(stage().getWidth() <= screen.getWidth() && stage().getHeight() <= screen.getHeight(), "fits the screen");
            checkEveryPage(screen == LARGE);
            onFx(() -> {
                stage().setWidth(SettingsWindow.MIN_WIDTH);
                stage().setHeight(SettingsWindow.MIN_HEIGHT);
                return null;
            });
            settle();
            checkEveryPage(false);
            close();
        }
    }

    private void checkEveryPage(boolean roomForEverything) throws Exception {
        for (SettingsPage page : pages()) {
            choose(page.id());
            for (int sheet = 0; sheet < page.sheets().size(); sheet++) {
                select(page, sheet);
                ScrollPane scroll = (ScrollPane) page.sheets().get(sheet).view();
                String where = page.title() + " at " + stage().getWidth() + " x " + stage().getHeight();
                onFx(() -> {
                    assertEquals(1, below(scroll, ScrollPane.class).size(), where + ": one scroll container, not one inside another");
                    for (ScrollBar bar : below(dialog.getDialogPane(), ScrollBar.class)) {
                        if (bar.getOrientation() == Orientation.HORIZONTAL) assertFalse(shown(bar), where + ": no horizontal scroll bar");
                    }
                    Bounds port = scroll.localToScene(scroll.getLayoutBounds());
                    Parent cards = (Parent) scroll.getContent();
                    double needed = cards.getLayoutBounds().getHeight();
                    boolean tooLow = needed > scroll.getViewportBounds().getHeight() + 0.5;
                    boolean bar = scroll.lookupAll(".scroll-bar").stream().map(ScrollBar.class::cast)
                            .anyMatch(each -> each.getOrientation() == Orientation.VERTICAL && shown(each));
                    assertEquals(tooLow, bar, where + ": a vertical bar exactly when the page is taller than the window");
                    if (roomForEverything && !page.longList()) assertFalse(bar, where + ": on a normal screen everything is in sight");
                    double right = port.getMinX() + scroll.getViewportBounds().getWidth();
                    for (Node node : below(cards, Node.class)) {
                        // A text field shows as much of its text as fits.
                        if (!shown(node) || node.getParent() != null && inside(node.getParent(), TextInputControl.class)) continue;
                        Bounds bounds = node.localToScene(node.getLayoutBounds());
                        assertTrue(bounds.getMaxX() <= right + 0.5, where + ": cut off at the side: " + node);
                    }
                    for (Labeled text : below(cards, Labeled.class)) {
                        // A choice may shorten its entry, its list shows it whole.
                        if (!shown(text) || text.getText() == null || inside(text, ComboBox.class) || inside(text, ColorPicker.class)) continue;
                        // A path may be shortened in its middle, its tooltip shows it whole.
                        if (text.getTextOverrun() == OverrunStyle.CENTER_ELLIPSIS && text.getTooltip() != null) continue;
                        if (text.lookup(".text") instanceof Text drawn) {
                            assertEquals(text.getText().replaceAll("\\s", ""), drawn.getText().replaceAll("\\s", ""), where + ": shortened");
                        }
                    }
                    // The end of the page can be reached.
                    scroll.setVvalue(scroll.getVmax());
                    scroll.layout();
                    double end = cards.localToScene(cards.getLayoutBounds()).getMaxY();
                    assertTrue(end <= port.getMaxY() + 0.5, where + ": the last card is reachable");
                    scroll.setVvalue(0);
                    return null;
                });
            }
        }
    }

    @Test void everythingEnteredIsStoredAndShownAgain() throws Exception {
        String profile = onFx(() -> stores.profiles.create("Trend", List.of()).id());
        TimeframePreferences layers = TimeframePreferences.defaults().withLayer(AnalysisLayer.FIGURES, false).withLayer(AnalysisLayer.EXTRA_AVERAGES, true);
        TimeframeSettings.get().update(layers);
        FinderDefaults.get().save(FinderKind.WARRANTS, "", Map.of("Emittent", "Morgan Stanley"));
        open(null, LARGE);
        choose("general");
        onFx(() -> {
            // Typed, not confirmed with Enter.
            this.<Spinner<Integer>>control("tooltip-delay").getEditor().setText("650");
            this.<CheckBox>control("search-field-grows").setSelected(false);
            return null;
        });
        choose("appearance");
        onFx(() -> {
            this.<ComboBox<Theme>>control("theme").setValue(Theme.DARK);
            this.<Spinner<Integer>>control("snap-rows").getValueFactory().setValue(3);
            this.<Spinner<Integer>>control("snap-columns").getValueFactory().setValue(4);
            ComboBox<SnapLayout> layout = control("snap-layout");
            SnapLayout own = layout.getItems().stream().filter(entry -> entry.id().equals(SnapLayout.CUSTOM_ID)).findFirst().orElseThrow();
            assertEquals("Individuell 3 × 4", own.name(), "the own grid is named by the numbers beside it");
            layout.setValue(own);
            this.<Spinner<Integer>>control("snap-gap").getEditor().setText("6");
            return null;
        });
        choose("chart");
        onFx(() -> {
            this.<ComboBox<String>>control("default-indicator-profile").setValue(profile);
            this.<CheckBox>control("timeframe-enabled-FOUR_YEARS").setSelected(false);
            this.<ColorPicker>control("timeframe-colour-ONE_DAY").setValue(Color.web("#00C853"));
            return null;
        });
        choose("patterns");
        onFx(() -> {
            StrictnessChoice strictness = control("pattern-strictness");
            strictness.setValue(strictness.getItems().stream().filter(degree -> degree.label().equals("Streng")).findFirst().orElseThrow());
            return null;
        });
        select(page("patterns"), 1);
        onFx(() -> {
            // Typed, not confirmed with Enter.
            this.<Spinner<Integer>>control("pattern-doji-body").getEditor().setText("12");
            return null;
        });
        choose("venue");
        onFx(() -> {
            ComboBox<String> preferred = control("preferred-exchange");
            assertEquals("Automatisch", preferred.getConverter().toString(preferred.getValue()), "nothing is preferred at first");
            assertEquals(List.of("Automatisch", "Xetra", "Frankfurt", "Tradegate", "Stuttgart"), preferred.getItems().stream()
                    .map(preferred.getConverter()::toString).limit(5).toList());
            preferred.setValue("XTR");
            this.<TextField>control("chart-exchanges").setText("tdg; fra,  xtr");
            return null;
        });
        choose("trader");
        onFx(() -> {
            this.<ComboBox<TraderProfile.Horizon>>control("trader-horizon").setValue(TraderProfile.Horizon.DAYS);
            this.<TextField>control("trader-loss").setText("75,50");
            this.<TextField>control("trader-stake").setText("viel");
            this.<CheckBox>control("trader-rising").fire();
            return null;
        });
        assertFalse(stores.trader.chosen(), "nothing applies before it is saved");
        // An advisor changes something else meanwhile.
        stores.trader.change(value -> value.withExperience(TraderProfile.Experience.BEGINNER));
        choose("research");
        onFx(() -> {
            this.<Spinner<Integer>>control("informer-days").getEditor().setText("30");
            assertNull(find("finder-defaults-none"));
            Button remove = below(dialog.getDialogPane(), Button.class).stream().filter(button -> "Entfernen".equals(button.getText()))
                    .findFirst().orElseThrow();
            remove.fire();
            return null;
        });
        settle();
        assertNotNull(find("finder-defaults-none"), "the list follows at once");
        choose("notices");
        onFx(() -> {
            assertFalse(this.<ComboBox<String>>control("notice-advisor").isDisabled());
            this.<ComboBox<String>>control("notice-sound").setValue(NoticeSettings.BELL);
            this.<CheckBox>control("notice-speak").setSelected(false);
            assertTrue(this.<ComboBox<String>>control("notice-advisor").isDisabled(), "nobody speaks, nobody to choose");
            this.<ComboBox<LocalTime>>control("notice-quiet-from").setValue(LocalTime.of(21, 30));
            assertEquals(NoticeSettings.Choice.STANDARD, NoticeSettings.get().current(), "heard at once, kept only on saving");
            ComboBox<Integer> expiry = control("product-expiry");
            assertEquals(List.of("30, 10 und 3 Tage vorher", "10 und 3 Tage vorher", "3 Tage vorher", "Nie"),
                    expiry.getItems().stream().map(expiry.getConverter()::toString).toList());
            expiry.setValue(10);
            this.<ComboBox<Double>>control("product-barrier").setValue(0.0);
            this.<CheckBox>control("product-quotes").setSelected(false);
            assertEquals(ProductReminders.USUAL, stores.products.current().reminders());
            return null;
        });
        choose("advisors");
        onFx(() -> {
            this.<ComboBox<AdvisorRights.Level>>control("advisor-erase-drawings").setValue(AdvisorRights.Level.NEVER);
            this.<ComboBox<Integer>>control("background-cents").setValue(50);
            assertEquals(BackgroundModel.Limits.STANDARD, stores.background.limits(), "kept only on saving");
            return null;
        });
        choose("shortcuts");
        onFx(() -> {
            this.<TextField>control("shortcut-chart-reset").fireEvent(
                    new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.R, false, true, true, false));
            return null;
        });
        choose("login");
        onFx(() -> {
            this.<ComboBox<String>>control("keepass-entry").getEditor().setText("Mein comdirect-Eintrag");
            this.<CheckBox>control("keep-alive").setSelected(false);
            this.<Spinner<Integer>>control("keep-alive-minutes").getValueFactory().setValue(9);
            return null;
        });
        select(page("login"), 1);
        onFx(() -> {
            this.<TextField>control("locator-username").setText("#custom-user");
            return null;
        });
        save();
        assertFalse(dialog.isShowing(), "saved and closed");

        // Read again from the stores, as after a restart.
        SettingsFixture restarted = onFx(() -> new SettingsFixture(directory));
        assertEquals(650, TooltipDelay.get().millis());
        assertFalse(SearchFieldWidth.get().grows());
        assertEquals(Theme.DARK, ThemeManager.get().theme());
        assertEquals(SnapLayout.CUSTOM_ID, SnapSettings.get().defaultLayoutId());
        assertEquals(List.of(3, 4, 6), List.of(SnapSettings.get().customRows(), SnapSettings.get().customColumns(), SnapSettings.get().gap()));
        assertEquals(profile, restarted.profiles.snapshot().defaultId());
        TimeframePreferences timeframes = TimeframeSettings.get().preferences();
        assertFalse(timeframes.enabled(Timeframe.FOUR_YEARS));
        assertEquals("#00C853", timeframes.colour(Timeframe.ONE_DAY));
        assertEquals(layers.layers(), timeframes.layers(), "the reference layers chosen in the panels stay");
        assertEquals(PatternSettings.of(PatternStrictness.STRICT).with(PatternTolerance.DOJI_BODY, 0.12), PatternRules.inForce());
        assertEquals("XTR", restarted.defaults.policy().preferredExchange());
        assertTrue(restarted.defaults.policy().preselectChartVenue());
        assertEquals(List.of("TDG", "FRA", "XTR"), restarted.defaults.policy().chartExchanges());
        TraderProfile trader = restarted.trader.current();
        assertEquals(TraderProfile.Horizon.DAYS, trader.horizon());
        assertEquals(Money.eur("75.50"), trader.lossPerTrade());
        assertEquals(TraderProfile.standard().stakePerTrade(), trader.stakePerTrade(), "a word is no amount");
        assertFalse(trader.risingOnly());
        assertEquals(TraderProfile.Experience.BEGINNER, trader.experience(), "what was not touched here stays");
        assertEquals(NoticeSettings.Choice.STANDARD.withSound(NoticeSettings.BELL).withSpeak(false).withQuiet(true, LocalTime.of(21, 30), LocalTime.of(7, 0)),
                NoticeSettings.get().current());
        assertEquals(new ProductReminders(10, ProductReminders.USUAL.decay(), 0, ProductReminders.USUAL.reportDays(), false),
                restarted.products.current().reminders());
        assertEquals(30, restarted.login.informerRefreshDays());
        assertTrue(FinderDefaults.get().all().isEmpty());
        assertEquals(AdvisorRights.Level.NEVER, AdvisorRights.eraseUserDrawings());
        assertEquals(new BackgroundModel.Limits(true, 50), restarted.background.limits());
        assertEquals(KeyChord.parse("Ctrl+Alt+R"), restarted.shortcuts.binding(DeskShortcuts.CHART_RESET).orElseThrow());
        assertEquals("Mein comdirect-Eintrag", restarted.login.entryTitle());
        assertFalse(restarted.login.automatic());
        assertFalse(restarted.login.keepAlive());
        assertEquals(9, restarted.login.keepAliveMinutes());
        assertEquals("#custom-user", restarted.locators.load().username());

        stores = restarted;
        open("login", LARGE);
        assertEquals("Mein comdirect-Eintrag", this.<ComboBox<String>>control("keepass-entry").getEditor().getText());
        assertFalse(this.<CheckBox>control("keep-alive").isSelected());
        choose("venue");
        assertEquals("XTR", this.<ComboBox<String>>control("preferred-exchange").getValue());
        assertEquals("TDG, FRA, XTR", this.<TextField>control("chart-exchanges").getText());
        choose("chart");
        assertFalse(this.<CheckBox>control("timeframe-enabled-FOUR_YEARS").isSelected());
        choose("general");
        assertEquals(650, this.<Spinner<Integer>>control("tooltip-delay").getValue());
        assertFalse(this.<CheckBox>control("search-field-grows").isSelected());
    }

    @Test void cancellingLeavesTheStoredValues() throws Exception {
        TimeframeSettings.get().update(TimeframePreferences.defaults());
        BrokerLoginSettings login = stores.login;
        login.saveKeepAlive(true, 4);
        int[] reloads = new int[1];
        var subscription = TimeframeSettings.get().onChange(ignored -> reloads[0]++);
        SearchFieldWidth.get().setGrows(true);
        open("general", LARGE);
        onFx(() -> {
            this.<CheckBox>control("search-field-grows").setSelected(false);
            return null;
        });
        choose("venue");
        onFx(() -> {
            this.<ComboBox<String>>control("preferred-exchange").setValue("STG");
            return null;
        });
        choose("trader");
        onFx(() -> {
            this.<TextField>control("trader-loss").setText("9999");
            return null;
        });
        choose("login");
        onFx(() -> {
            this.<Spinner<Integer>>control("keep-alive-minutes").getValueFactory().setValue(9);
            button("Abbrechen").fire();
            return null;
        });
        assertFalse(dialog.isShowing());
        assertTrue(SearchFieldWidth.get().grows());
        assertEquals("", stores.defaults.policy().preferredExchange());
        assertEquals(4, login.keepAliveMinutes());
        assertFalse(stores.trader.chosen());

        // Saving without a change to the timeframes does not reload the open panels.
        open(null, LARGE);
        save();
        assertFalse(dialog.isShowing());
        assertEquals(0, reloads[0]);
        subscription.close();
    }

    @Test void aProblemKeepsTheWindowOpenAndShowsItsPage() throws Exception {
        open("shortcuts", LARGE);
        onFx(() -> {
            this.<TextField>control("shortcut-chart-reset").fireEvent(
                    new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.K, false, true, false, false));
            return null;
        });
        settle();
        Label message = control("settings-message");
        assertTrue(message.isVisible() && message.getText().startsWith("Strg+K ist mehrfach belegt"), message.getText());
        assertNotEquals(this.<Labeled>control("settings-tab-general").getTextFill(), message.getTextFill(), "it stands out");
        onFx(() -> {
            UiPreview.write(dialog.getDialogPane(), "settings-problem.png");
            return null;
        });
        choose("venue");
        assertFalse(message.isVisible(), "another page is not blamed");
        onFx(() -> {
            this.<ComboBox<String>>control("preferred-exchange").setValue("STG");
            return null;
        });
        save();
        assertTrue(dialog.isShowing(), "nothing is lost");
        assertEquals("shortcuts", nav().chosen().id());
        assertTrue(message.isVisible());
        assertEquals("", stores.defaults.policy().preferredExchange(), "nothing is stored by halves");

        onFx(() -> {
            this.<TextField>control("shortcut-chart-reset").fireEvent(
                    new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.DELETE, false, false, false, false));
            return null;
        });
        save();
        assertFalse(dialog.isShowing());
        assertEquals("STG", stores.defaults.policy().preferredExchange());
    }

    /** What the language models cost today stands below the limit, the dearest first, and follows while the window is open. */
    @Test void theCostsOfTheDayFollowWhileTheWindowIsOpen() throws Exception {
        open("advisors", LARGE);
        assertTrue(texts().contains("Heute wurde noch kein Sprachmodell gefragt."), texts().toString());
        ComboBox<Integer> most = control("background-cents");
        assertEquals("höchstens 10 US-Cent am Tag", most.getConverter().toString(most.getValue()));
        assertEquals("höchstens 1,00 $ am Tag", most.getConverter().toString(100));

        stores.background.note("Gespräche mit den Beratern", 0.184, false);
        stores.background.note("Zeichnungen am Whiteboard", 0.012, true);
        settle();
        List<String> shown = texts();
        assertEquals(List.of("Gespräche mit den Beratern", "18 US-Cent", "Zeichnungen am Whiteboard", "etwa 1,2 US-Cent", "Zusammen", "20 US-Cent"),
                shown.subList(shown.indexOf("Gespräche mit den Beratern"), shown.size()));
        onFx(() -> {
            this.<CheckBox>control("background-on").setSelected(false);
            assertTrue(most.isDisabled(), "nobody asks, nothing to limit");
            UiPreview.write(dialog.getDialogPane(), "settings-ai-costs.png");
            return null;
        });
        save();
        assertEquals(new BackgroundModel.Limits(false, 10), stores.background.limits());
        stores.background.note("Gespräche mit den Beratern", 0.01, false);
        settle();
    }

    /** The texts of the page in front, from top to bottom. */
    private List<String> texts() throws Exception {
        return onFx(() -> below(nav().chosen().view(), Label.class).stream().map(Label::getText).toList());
    }

    /** What cannot work is grey: the automatic login needs the coupling, the last timeframe has to stay. */
    @Test void impossibleChoicesAreNotOffered() throws Exception {
        KeePassAccess keePass = stores.accesses.keePass();
        keePass.take(keePass.more().getFirst());
        open("login", LARGE);
        assertTrue(this.<CheckBox>control("login-automatic").isDisabled());
        assertTrue(this.<CheckBox>control("login-headless").isDisabled());
        assertTrue(control("keepass-lacking").isVisible());
        onFx(() -> {
            this.<Hyperlink>control("keepass-lacking").fire();
            return null;
        });
        assertEquals("access", nav().chosen().id(), "where it is coupled");
        onFx(() -> {
            this.<Button>control("access-keepass-act").fire();
            return null;
        });
        choose("login");
        assertFalse(this.<CheckBox>control("login-automatic").isDisabled());
        assertFalse(control("keepass-lacking").isVisible());
        close();
        keePass.take(keePass.more().getFirst());

        // Stored as switched on while the coupling is gone: it is said, and can still be switched off.
        stores.login.save(true, "Eintrag", false);
        open("login", LARGE);
        CheckBox automatic = control("login-automatic");
        assertFalse(automatic.isDisabled());
        assertTrue(this.<Label>control("settings-message").getText().contains("muss KeePass gekoppelt sein"));
        onFx(() -> {
            automatic.fire();
            return null;
        });
        assertTrue(automatic.isDisabled());
        assertFalse(control("settings-message").isVisible());
        choose("chart");
        onFx(() -> {
            for (Timeframe timeframe : Timeframe.values()) this.<CheckBox>control("timeframe-enabled-" + timeframe.name()).setSelected(false);
            return null;
        });
        save();
        assertTrue(dialog.isShowing());
        assertTrue(this.<Label>control("settings-message").getText().contains("mindestens einen Zeitraum"));
    }

    @Test void theTabsAreReachableByKeyAndThePageIsRemembered() throws Exception {
        open(null, LARGE);
        assertEquals("general", nav().chosen().id(), "the first page the first time");
        assertTrue(nav().isFocused(), "the arrow keys go through the tabs at once");
        press(KeyCode.DOWN, false, false);
        assertEquals("appearance", nav().chosen().id());
        press(KeyCode.TAB, true, false);
        assertEquals("chart", nav().chosen().id());
        onFx(() -> {
            control("timeframe-reset").requestFocus();
            return null;
        });
        press(KeyCode.TAB, true, true);
        assertEquals("appearance", nav().chosen().id(), "from inside a page as well");
        press(KeyCode.PAGE_UP, true, false);
        press(KeyCode.PAGE_UP, true, false);
        assertEquals("backup", nav().chosen().id(), "before the first comes the last");
        close();
        open(null, LARGE);
        assertEquals("backup", nav().chosen().id());
        close();
        open("sound", LARGE);
        assertEquals("sound", nav().chosen().id(), "a caller can ask for a page");
    }

    /** Opened as the menu does it. The window has no frame of the system, so its own edges have to work. */
    @Test void theWindowIsResizedAtItsEdgesAndKeepsItsSize() throws Exception {
        Stage stage = show();
        double width = stage.getWidth();
        double height = stage.getHeight();
        double left = stage.getX();
        double top = stage.getY();
        assertTrue(width >= SettingsWindow.MIN_WIDTH && height >= SettingsWindow.MIN_HEIGHT, width + " x " + height);
        drag(stage, width - 2, height - 2, 60, -90);
        assertEquals(List.of(left, top, width + 60, height - 90), bounds(stage), "the lower right corner");
        drag(stage, 1, 200, -40, 25);
        assertEquals(List.of(left - 40, top, width + 100, height - 90), bounds(stage), "the left edge moves only sideways");
        drag(stage, 200, 100, 50, 50);
        assertEquals(List.of(left - 40, top, width + 100, height - 90), bounds(stage), "nothing happens inside");
        drag(stage, 1, 1, 2000, 2000);
        assertEquals(List.of(left + width + 60 - SettingsWindow.MIN_WIDTH, top + height - 90 - SettingsWindow.MIN_HEIGHT,
                SettingsWindow.MIN_WIDTH, SettingsWindow.MIN_HEIGHT), bounds(stage), "never smaller than its pages need");
        drag(stage, SettingsWindow.MIN_WIDTH - 1, 100, 75, 0);
        close(stage);

        Stage again = show();
        assertEquals(List.of(SettingsWindow.MIN_WIDTH + 75, SettingsWindow.MIN_HEIGHT), bounds(again).subList(2, 4), "it comes back in this size");
        close(again);
    }

    @Test void everyPageInBothThemes() throws Exception {
        for (Theme theme : Theme.values()) {
            for (Rectangle2D screen : List.of(LARGE, SMALL)) {
                // Closing the window before brought the default theme back.
                onFx(() -> {
                    ThemeManager.get().preview(theme);
                    return null;
                });
                open("general", screen);
                for (SettingsPage page : pages()) {
                    choose(page.id());
                    for (int sheet = 0; sheet < page.sheets().size(); sheet++) {
                        select(page, sheet);
                        String name = "settings-" + theme.name().toLowerCase(Locale.ROOT) + (screen == LARGE ? "" : "-small") + "-" + page.id()
                                + (page.sheets().size() > 1 ? "-" + (sheet + 1) : "") + ".png";
                        onFx(() -> {
                            UiPreview.write(dialog.getDialogPane(), name);
                            return null;
                        });
                    }
                }
                close();
            }
        }
    }

    private void open(String pageId, Rectangle2D screen) throws Exception {
        dialog = onFx(() -> {
            Dialog<Void> built = new SettingsWindow(stores.pages()::create).build(null, pageId, screen);
            built.show();
            return built;
        });
        settle();
    }

    /** Through the call that waits until the window is closed; it answers once the window stands on the screen. */
    private Stage show() throws Exception {
        Platform.runLater(() -> new SettingsWindow(stores.pages()::create).show(null, "general"));
        settle();
        return onFx(() -> Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                .filter(stage -> "Einstellungen".equals(stage.getTitle())).findFirst().orElseThrow());
    }

    private static void close(Stage stage) throws Exception {
        onFx(() -> {
            stage.close();
            return null;
        });
        settle();
    }

    private static List<Double> bounds(Stage stage) {
        return List.of(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
    }

    /** Presses at a point of the window, moves by this much and lets go. */
    private static void drag(Stage stage, double x, double y, double dx, double dy) throws Exception {
        double screenX = stage.getX() + x;
        double screenY = stage.getY() + y;
        onFx(() -> {
            Node root = stage.getScene().getRoot();
            root.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, x, y, screenX, screenY));
            root.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, x + dx / 2, y + dy / 2, screenX + dx / 2, screenY + dy / 2));
            root.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, x + dx, y + dy, screenX + dx, screenY + dy));
            root.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, x + dx, y + dy, screenX + dx, screenY + dy));
            return null;
        });
        settle();
    }

    private static MouseEvent mouse(EventType<MouseEvent> type, double x, double y, double screenX, double screenY) {
        return new MouseEvent(type, x, y, screenX, screenY, MouseButton.PRIMARY, 1, false, false, false, false,
                type != MouseEvent.MOUSE_RELEASED, false, false, false, false, false, null);
    }

    private void save() throws Exception {
        onFx(() -> {
            button("Speichern").fire();
            return null;
        });
        settle();
    }

    private Button button(String text) {
        return below(dialog.getDialogPane(), Button.class).stream().filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
    }

    private Stage stage() {
        return (Stage) dialog.getDialogPane().getScene().getWindow();
    }

    private SettingsNav nav() {
        return (SettingsNav) dialog.getDialogPane().lookup("#settings-nav");
    }

    private List<SettingsPage> pages() {
        return nav().getItems();
    }

    private SettingsPage page(String id) {
        return pages().stream().filter(page -> page.id().equals(id)).findFirst().orElseThrow();
    }

    private void choose(String id) throws Exception {
        onFx(() -> {
            nav().choose(page(id));
            return null;
        });
        settle();
    }

    private void select(SettingsPage page, int sheet) throws Exception {
        onFx(() -> {
            page.select(sheet);
            return null;
        });
        settle();
    }

    private void press(KeyCode code, boolean control, boolean shift) throws Exception {
        onFx(() -> {
            Node focus = dialog.getDialogPane().getScene().getFocusOwner();
            focus.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, control, false, false));
            return null;
        });
        settle();
    }

    private Node find(String id) {
        return dialog.getDialogPane().lookup("#" + id);
    }

    @SuppressWarnings("unchecked")
    private <T extends Node> T control(String id) {
        Node node = find(id);
        assertNotNull(node, id);
        return (T) node;
    }

    private static boolean shown(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (!at.isVisible()) return false;
        }
        return true;
    }

    private static boolean inside(Node node, Class<?> type) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (type.isInstance(at)) return true;
        }
        return false;
    }

    /** The node itself and everything below it of this type. */
    private static <T> List<T> below(Node node, Class<T> type) {
        List<T> found = new ArrayList<>();
        if (type.isInstance(node)) found.add(type.cast(node));
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) found.addAll(below(child, type));
        }
        return found;
    }

    /** Lets everything run that was put off, and two layout passes. */
    private static void settle() throws Exception {
        for (int i = 0; i < 2; i++) {
            java.util.concurrent.CountDownLatch pulse = new java.util.concurrent.CountDownLatch(2);
            onFx(() -> {
                new javafx.animation.AnimationTimer() {
                    @Override public void handle(long now) {
                        pulse.countDown();
                        if (pulse.getCount() == 0) stop();
                    }
                }.start();
                Platform.requestNextPulse();
                return null;
            });
            assertTrue(pulse.await(10, TimeUnit.SECONDS));
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        try {
            return task.get(30, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException failure) {
            if (failure.getCause() instanceof AssertionError assertion) throw assertion;
            throw failure;
        }
    }
}
