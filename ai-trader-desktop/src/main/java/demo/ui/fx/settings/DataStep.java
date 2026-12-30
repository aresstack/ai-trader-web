package demo.ui.fx.settings;

import com.aresstack.aitrader.application.sources.DataSource;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.toolwindow.Icons;

import java.util.List;

/**
 * The second step of the setup: the free providers of news and reports. What costs money or runs on an own computer is
 * offered among all accesses in the settings, not to somebody who only begins.
 */
final class DataStep extends SettingsPage {
    private static final List<DataSource> FREE = List.of(SourceCatalog.FINNHUB, SourceCatalog.MARKETAUX, SourceCatalog.SEC);

    private final AccessRows rows;

    DataStep(Accesses accesses) {
        super("data", "Nachrichten und Daten", Icons.NEWS);
        rows = new AccessRows(accesses, this::tell);
        SettingsSection card = section("Kostenlose Anbieter");
        rows.needKeePass(card, () -> turnTo(LoginStep.KEEPASS));
        for (DataSource source : FREE) accesses.find(source.id()).ifPresent(access -> rows.add(card, access));
        tell();
    }

    private void tell() {
        done(rows.anyWorks());
        busy(rows.keeping());
        problem(rows.problem());
    }

    @Override protected void shown() {
        rows.look();
    }

    @Override protected void closed() {
        rows.close();
    }
}
