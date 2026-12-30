package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.comdirect.LoginLocatorSettings;
import com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings;
import com.aresstack.aitrader.adapter.local.background.JsonSpendingStore;
import com.aresstack.aitrader.adapter.local.product.JsonProductMemoryStore;
import com.aresstack.aitrader.adapter.local.trader.JsonTraderProfileStore;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.PlainModel;
import com.aresstack.aitrader.application.defaults.Defaults;
import com.aresstack.aitrader.application.defaults.SelectionPolicy;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.product.ProductMemory;
import com.aresstack.aitrader.application.profiles.IndicatorProfiles;
import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.shortcut.Shortcuts;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.informer.FinderDefaults;
import demo.ui.fx.notify.NoticeSettings;
import demo.ui.fx.research.evidence.PatternPreferences;
import demo.ui.fx.research.sources.DemoSources;
import demo.ui.fx.setup.BackupDesk;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.timeframe.TimeframeSettings;
import demo.ui.fx.window.SnapSettings;
import demo.ui.fx.workspace.JsonIndicatorProfileStore;
import demo.ui.fx.workspace.JsonSelectionPolicyStore;
import demo.ui.fx.workspace.JsonShortcutStore;

import java.nio.file.Path;
import java.time.Clock;

/**
 * Every store the settings window writes to, the files in a directory of the test and the preferences in memory.
 * Made a second time over the same directory, it reads what the first one stored, as a restart does.
 */
final class SettingsFixture {
    final BrokerLoginSettings login = new BrokerLoginSettings();
    final LoginLocatorSettings locators = new LoginLocatorSettings();
    final Defaults defaults;
    final IndicatorProfiles profiles;
    final Shortcuts shortcuts;
    final TraderProfiles trader;
    final BackgroundModel background;
    final ProductMemory products;
    final BackupDesk backups;
    final Accesses accesses;

    SettingsFixture(Path directory) {
        TimeframeSettings.get().install(directory.resolve("timeframes.json"));
        FinderDefaults.get().install(directory.resolve("finder-defaults.json"));
        PatternPreferences.get().install(directory.resolve("patterns.json"));
        SnapSettings.get().install(directory.resolve("snap-layout.json"));
        NoticeSettings.get().install(directory.resolve("notice-settings.json"));
        defaults = new Defaults(new JsonSelectionPolicyStore(directory.resolve("defaults.json")), SelectionPolicy.defaults("FRA"));
        profiles = new IndicatorProfiles(new JsonIndicatorProfileStore(directory.resolve("indicator-profiles.json")));
        shortcuts = new Shortcuts(DeskShortcuts.catalog(), new JsonShortcutStore(directory.resolve("shortcuts.json")));
        trader = new TraderProfiles(new JsonTraderProfileStore(directory.resolve("trader.json")), Runnable::run);
        background = new BackgroundModel(PlainModel.none(""), new JsonSpendingStore(directory.resolve("spending.json")), BackgroundModel.Shelf.none(),
                BackgroundModel.Teller.silent(), Clock.systemDefaultZone());
        products = new ProductMemory(new JsonProductMemoryStore(directory.resolve("products.json")), Runnable::run);
        backups = BackupDesk.open(directory, false);
        // Invented ones: no provider is asked and nobody's KeePass is touched.
        DataSources sources = new DataSources(Clock.systemUTC());
        DemoSources.fill(sources);
        accesses = Accesses.demo(new ConnectionController(new NoSession()), sources, Runnable::run);
    }

    SettingsPages pages() {
        return new SettingsPages(login, accesses, locators).defaults(defaults).indicatorProfiles(profiles).shortcuts(shortcuts).trader(trader)
                .notices(NoticeSettings.get(), "").products(products).background(background).backups(backups);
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
