package demo.ui.fx.research.screener;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.panel.InstrumentActions.Target;
import demo.ui.fx.workspace.DesktopContext;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Puts a security on the user's lists or takes it off, from the right-click menu of every window that shows one. */
final class WatchlistMenu {
    private static final String ID = "watchlist";
    private static final int ORDER = 400;

    private final DesktopContext context;

    private WatchlistMenu(DesktopContext context) {
        this.context = context;
    }

    static void register(DesktopContext context) {
        if (context == null || context.watchlists() == null || context.research() == null) return;
        WatchlistMenu menu = new WatchlistMenu(context);
        context.research().find(InstrumentActions.class).ifPresent(actions -> actions.register(ID, ORDER, menu::items));
    }

    /** One entry while there is one list, a menu with a tick per list as soon as there are more. */
    private List<MenuItem> items(Target target) {
        List<Watchlist> lists = context.watchlists().all();
        if (lists.size() <= 1) {
            Watchlist only = lists.isEmpty() ? null : lists.getFirst();
            boolean on = only != null && !entries(only, target.instrument()).isEmpty();
            String name = only == null ? "Watchlist" : "„" + only.name() + "“";
            MenuItem item = new MenuItem(on ? "Aus " + name + " entfernen" : only == null ? "Zur Watchlist hinzufügen" : "Zu " + name + " hinzufügen");
            item.setOnAction(event -> put(only == null ? null : only.id(), target, !on));
            return List.of(item);
        }
        Menu menu = new Menu("Watchlist");
        for (Watchlist list : lists) {
            CheckMenuItem item = new CheckMenuItem(list.name());
            item.setSelected(!entries(list, target.instrument()).isEmpty());
            item.setOnAction(event -> put(list.id(), target, item.isSelected()));
            menu.getItems().add(item);
        }
        return List.of(menu);
    }

    /** The venue does not matter: listed with another one it is on the list all the same. */
    private static List<WatchlistEntry> entries(Watchlist list, Instrument instrument) {
        return list.entries().stream().filter(entry -> entry.listing().instrumentId().equals(instrument.id())
                || !entry.isin().isEmpty() && entry.isin().equals(instrument.isin())).toList();
    }

    private void put(String list, Target target, boolean on) {
        context.worker().execute(() -> {
            try {
                Instrument instrument = target.instrument();
                if (!on) {
                    context.watchlists().find(list).map(found -> entries(found, instrument)).orElse(List.of())
                            .forEach(entry -> context.watchlists().remove(list, entry.listing().id()));
                    return;
                }
                Listing listing = target.listing() != null ? target.listing()
                        : context.listingPreference().choose(instrument, context.overview().listings(instrument)).orElse(null);
                if (listing == null) throw new IllegalStateException("kein Handelsplatz");
                context.watchlists().add(list, new WatchlistEntry(instrument.name(), listing, "", instrument.isin(), instrument.wkn()));
            } catch (RuntimeException failure) {
                Logger.getLogger(WatchlistMenu.class.getName()).log(Level.WARNING, "Watchlist nicht geändert: " + target.instrument().name(), failure);
            }
        });
    }
}
