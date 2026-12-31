package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.comdirect.LoginLocatorSettings;
import com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings;
import com.aresstack.aitrader.adapter.local.background.JsonSpendingStore;
import com.aresstack.aitrader.adapter.local.cost.JsonFeeTariffSource;
import com.aresstack.aitrader.adapter.local.product.JsonProductMemoryStore;
import com.aresstack.aitrader.adapter.local.trader.JsonTraderProfileStore;
import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.ModelPrice;
import com.aresstack.aitrader.application.background.PlainModel;
import com.aresstack.aitrader.application.chart.template.ChartTemplates;
import com.aresstack.aitrader.application.daily.DailyPreferences;
import com.aresstack.aitrader.application.defaults.Defaults;
import com.aresstack.aitrader.application.defaults.SelectionPolicy;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.product.ProductMemory;
import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.shortcut.Shortcuts;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import demo.ui.fx.assistant.AdvisorHabits;
import demo.ui.fx.assistant.ChosenVoice;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.assistant.VoiceSettings;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.informer.FinderDefaults;
import demo.ui.fx.notify.NoticeSettings;
import demo.ui.fx.research.company.RatingSettings;
import demo.ui.fx.research.daily.DailySettingsFile;
import demo.ui.fx.research.evidence.PatternPreferences;
import demo.ui.fx.research.sources.DemoSources;
import demo.ui.fx.setup.BackupDesk;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.DemoModels;
import demo.ui.fx.timeframe.TimeframeSettings;
import demo.ui.fx.window.SnapSettings;
import demo.ui.fx.workspace.JsonChartTemplateStore;
import demo.ui.fx.workspace.JsonSelectionPolicyStore;
import demo.ui.fx.workspace.JsonShortcutStore;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * Every store the settings window writes to, the files in a directory of the test and the preferences in memory.
 * Made a second time over the same directory, it reads what the first one stored, as a restart does.
 */
final class SettingsFixture {
    final BrokerLoginSettings login = new BrokerLoginSettings();
    final LoginLocatorSettings locators = new LoginLocatorSettings();
    final Defaults defaults;
    final ChartTemplates templates;
    final Shortcuts shortcuts;
    final TraderProfiles trader;
    final JsonFeeTariffSource fees;
    final BackgroundModel background;
    final ProductMemory products;
    final RatingSettings ratings;
    final DailyPreferences daily;
    final BackupDesk backups;
    final Accesses accesses;
    final ModelSettings models;
    final VoiceSettings voices;
    final FakeSpeech speech = new FakeSpeech();
    final AdvisorHabits habits = AdvisorHabits.kept(Preferences.userRoot().node("test/advisors"));
    final AdvisorChoices advisors;
    /** How often the settings led to the setup. */
    int setUps;
    /** How often the program was to start again. */
    int restarts;

    SettingsFixture(Path directory) {
        TimeframeSettings.get().install(directory.resolve("timeframes.json"));
        FinderDefaults.get().install(directory.resolve("finder-defaults.json"));
        PatternPreferences.get().install(directory.resolve("patterns.json"));
        SnapSettings.get().install(directory.resolve("snap-layout.json"));
        NoticeSettings.get().install(directory.resolve("notice-settings.json"));
        defaults = new Defaults(new JsonSelectionPolicyStore(directory.resolve("defaults.json")), SelectionPolicy.defaults("FRA"));
        templates = new ChartTemplates(new JsonChartTemplateStore(directory.resolve("chart-templates.json"), directory.resolve("indicator-profiles.json"), List.of()));
        shortcuts = new Shortcuts(DeskShortcuts.catalog(), new JsonShortcutStore(directory.resolve("shortcuts.json")));
        trader = new TraderProfiles(new JsonTraderProfileStore(directory.resolve("trader.json")), Runnable::run);
        fees = new JsonFeeTariffSource(directory.resolve("trading"));
        background = new BackgroundModel(PlainModel.none(""), new JsonSpendingStore(directory.resolve("spending.json")), BackgroundModel.Shelf.none(),
                BackgroundModel.Teller.silent(), Clock.systemDefaultZone());
        products = new ProductMemory(new JsonProductMemoryStore(directory.resolve("products.json")), Runnable::run);
        ratings = new RatingSettings(directory, Runnable::run);
        daily = new DailyPreferences(new DailySettingsFile(directory));
        backups = BackupDesk.open(directory, false);
        // Invented ones: no provider is asked and nobody's KeePass is touched.
        DataSources sources = new DataSources(Clock.systemUTC());
        DemoSources.fill(sources);
        models = DemoModels.settings(directory);
        accesses = Accesses.demo(new ConnectionController(new NoSession()), sources, models, Runnable::run);
        voices = new VoiceSettings(directory.resolve("assistant/voices.json"));
        advisors = new AdvisorChoices(models, DemoModels.services(), new ChosenVoice(speech, Advisor.staff(), () -> voices), habits);
    }

    SettingsPages pages() {
        return new SettingsPages(login, accesses, locators).defaults(defaults).chartTemplates(templates).shortcuts(shortcuts).trader(trader)
                .fees(fees, Clock.systemDefaultZone(), false)
                .notices(NoticeSettings.get(), "").products(products).ratings(ratings.weight()).daily(daily, () -> new BackgroundModel.Quote("demo/schnell", ModelPrice.UNKNOWN, 0.8, "")).background(background).backups(backups).advisors(advisors).setUp(() -> setUps++)
                .restart(() -> restarts++);
    }

    /** A broker nobody logs in to. */
    private static final class NoSession implements BrokerSessionPort {
        @Override public boolean isConnected() {
            return false;
        }

        @Override public void connect() {
        }

        @Override public void close() {
        }
    }
}
