package demo.ui.fx.research.trader;

import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trader.TraderProfile.Horizon;
import com.aresstack.aitrader.domain.trader.TraderProfile.Market;
import com.aresstack.aitrader.domain.trader.TraderProfile.Product;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.MultiChoiceMenu;
import demo.ui.fx.ui.ToggleSwitch;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.stage.Popup;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** "Mein Handel": set once, effective everywhere at once, kept for the next start, and reachable by the advisors. */
class TraderProfilePaneTest {
    @TempDir Path folder;

    @Test void theFeatureKeepsTheProfileAndOffersItsToolsWithoutTheApplicationKnowingThem() throws Exception {
        ResearchSetup first = setup();
        TraderFeature.install(first);
        TraderProfiles profiles = first.services().find(TraderProfiles.class).orElseThrow();
        assertFalse(profiles.chosen());
        DeskToolbox toolbox = first.services().find(DeskToolbox.class).orElseThrow();
        assertSame(toolbox, first.tools());
        assertEquals(List.of("trader_profile", "trader_profile_set"), toolbox.tools().stream().map(tool -> tool.name()).toList());
        toolbox.find("trader_profile_set").orElseThrow().handler().call(java.util.Map.of("horizon", "days"));

        ResearchSetup second = setup();
        TraderFeature.install(second);
        assertEquals(Horizon.DAYS, second.services().find(TraderProfiles.class).orElseThrow().current().horizon());
    }

    @Test void amountsAreReadAsGermansWriteThem() {
        assertEquals("2000", amount("2000"));
        assertEquals("2000", amount("2.000"));
        assertEquals("1234567.50", amount("1.234.567,50 €"));
        assertEquals("49.90", amount("49,90"));
        assertEquals("49.9", amount("49.9"));
        for (String wrong : List.of("", "viel", "0", "-5", "1.00.0", "2.0000", "1,234", "1000000000000"))
            assertTrue(TraderProfilePane.parse(wrong).isEmpty(), wrong);
        for (String shown : List.of("2.000", "49,90", "1.234.567,50"))
            assertEquals(shown, TraderProfilePane.text(TraderProfilePane.parse(shown).orElseThrow()));
    }

    @Test @EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
    void everyChangeAppliesAtOnceAndTheCardFollowsChangesFromElsewhere() throws Exception {
        onFx(() -> {
            ResearchSetup setup = setup();
            TraderFeature.install(setup);
            TraderProfiles profiles = setup.services().find(TraderProfiles.class).orElseThrow();
            Button anchor = new Button("⋯");
            Stage stage = new Stage();
            Scene scene = new Scene(new StackPane(anchor), 520, 420);
            ThemeManager.get().style(scene);
            stage.setScene(scene);
            stage.show();
            Popup card = null;
            try {
                MenuItem entry = TraderProfilePane.menuItem(setup.services(), anchor);
                assertFalse(entry.isDisable());
                assertTrue(TraderProfilePane.menuItem(new ResearchServices(), anchor).isDisable(), "greyed out without the service");
                card = TraderProfilePane.open(anchor, profiles);
                assertTrue(card.isShowing());
                TraderProfilePane pane = (TraderProfilePane) card.getContent().get(0);

                @SuppressWarnings("unchecked") var horizon = (CompactComboBox<Horizon>) pane.lookup("#trader-horizon");
                assertEquals(Horizon.WEEKS, horizon.getValue());
                horizon.setValue(Horizon.DAY);
                assertEquals(Horizon.DAY, profiles.current().horizon());

                TextField loss = (TextField) pane.lookup("#trader-loss");
                loss.setText("75,50");
                assertEquals("75.50", profiles.current().lossPerTrade().amount().toPlainString());
                loss.setText("viel");
                assertTrue(loss.getPseudoClassStates().contains(PseudoClass.getPseudoClass("invalid")));
                assertEquals("75.50", profiles.current().lossPerTrade().amount().toPlainString(), "a word changes nothing");

                @SuppressWarnings("unchecked") var markets = (MultiChoiceMenu<Market>) pane.lookup("#trader-markets");
                assertEquals("Alle Märkte", markets.getText());
                tick(markets, 1, false);
                tick(markets, 2, false);
                assertEquals("USA", markets.getText());
                assertEquals(Set.of(Market.USA), profiles.current().markets());
                tick(markets, 0, false);
                assertEquals(Set.of(Market.USA), profiles.current().markets(), "the last market cannot be taken away");

                @SuppressWarnings("unchecked") var preferred = (CompactComboBox<Product>) pane.lookup("#trader-preferred");
                assertEquals(Product.WARRANT, preferred.getValue());
                profiles.change(profile -> profile.withProducts(Set.of(Product.SHARE)));
                assertEquals(Product.SHARE, preferred.getValue(), "what is no longer bought is no longer preferred");
                preferred.setValue(Product.WARRANT);
                assertEquals(Set.of(Product.SHARE, Product.WARRANT), profiles.current().products());
                assertEquals("Aktien, Optionsscheine", ((MultiChoiceMenu<?>) pane.lookup("#trader-products")).getText());

                ((ToggleSwitch) pane.lookup("#trader-rising")).setSelected(false);
                assertFalse(profiles.current().risingOnly());

                profiles.change(profile -> profile.withMarkets(EnumSet.allOf(Market.class)).withHorizon(Horizon.MONTHS));
                assertEquals("Alle Märkte", markets.getText());
                assertEquals(Horizon.MONTHS, horizon.getValue(), "an advisor's change shows at once");
                demo.ui.fx.UiPreview.write(pane, "mein-handel.png");
            } finally {
                if (card != null) card.hide();
                stage.close();
            }
            return null;
        });
    }

    private static void tick(MultiChoiceMenu<Market> menu, int index, boolean ticked) {
        ((CheckBox) ((CustomMenuItem) menu.getItems().get(index)).getContent()).setSelected(ticked);
    }

    private static String amount(String text) {
        return TraderProfilePane.parse(text).orElseThrow().amount().toPlainString();
    }

    private ResearchSetup setup() {
        return new ResearchSetup(new TradingEnvironment(TradingMode.DEMO, Clock.systemUTC(), Runnable::run), folder, null, null,
                new ResearchServices(), null);
    }

    private static <T> void onFx(Callable<T> work) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        task.get(40, TimeUnit.SECONDS);
    }
}
