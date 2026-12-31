package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.indexes.DayPrice;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.today.cards.TodayInstruments.Found;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.research.screener.StockInstruments;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.text.CollationKey;
import java.text.Collator;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * A security in one of the lists: an index or a company. It stays the same object while its days and its price change, so
 * that a list only draws the cells anew that say something else.
 */
abstract class Quoted {
    private static final Collator GERMAN = Collator.getInstance(Locale.GERMAN);

    private final String isin, name;
    private final Supplier<HomeMarket> home;
    private final ReadOnlyObjectWrapper<Stored> stored = new ReadOnlyObjectWrapper<>(Stored.NONE);
    private final ReadOnlyObjectWrapper<DayPrice> price = new ReadOnlyObjectWrapper<>(DayPrice.NONE);
    /** The security as the broker knows it, as long as none of its days are stored. */
    private Found found;
    private boolean missing;
    private CollationKey key;

    /** @param home where its price is read; asked for only when nobody has stored its days */
    Quoted(String isin, String name, Supplier<HomeMarket> home) {
        this.isin = isin;
        this.name = name;
        this.home = home;
    }

    /** What the broker calls this kind of security. */
    abstract String type();

    final String isin() {
        return isin;
    }

    /** The name people know it by. */
    final String name() {
        return name;
    }

    final HomeMarket home() {
        return home.get();
    }

    /** For an order by name in which Ö stands beside O. */
    final CollationKey key() {
        if (key == null) key = GERMAN.getCollationKey(name);
        return key;
    }

    // ── What is known of it ─────────────────────────────────────

    final ReadOnlyObjectProperty<Stored> stored() {
        return stored.getReadOnlyProperty();
    }

    /** Null while no days are stored. */
    final StockFacts facts() {
        return stored.get().facts();
    }

    /** Newer days; a running price is only replaced when it is older than they are. */
    final void stored(StockFacts facts) {
        if (facts == null || facts == facts()) return;
        stored.set(Stored.of(facts));
        DayPrice now = price.get();
        if (now.at() == null || !now.at().isAfter(facts.readAt()) || Double.isNaN(now.change())) price.set(DayPrice.of(facts));
    }

    final ReadOnlyObjectProperty<DayPrice> price() {
        return price.getReadOnlyProperty();
    }

    final void price(DayPrice now) {
        price.set(now);
    }

    /** The security and its venue as far as anybody has asked the broker for it. */
    final Optional<Found> paper() {
        return facts() == null ? Optional.ofNullable(found) : Optional.of(new Found(StockInstruments.of(facts(), type()), facts().listing()));
    }

    /** @param paper null when the broker does not know the security */
    final void paper(Found paper) {
        found = paper;
        missing = paper == null;
    }

    /** Whether the broker has been asked and does not know it. */
    final boolean missing() {
        return missing && facts() == null;
    }

    // ── What can be done with it ────────────────────────────────

    final InstrumentTransfer transfer() {
        return paper().map(paper -> InstrumentTransfer.of(paper.instrument(), paper.listing())).orElseGet(() -> InstrumentTransfer.byId(isin, name));
    }

    final Optional<InstrumentActions.Target> target(Node owner) {
        double now = price.get().price();
        return paper().map(paper -> new InstrumentActions.Target(paper.instrument(), paper.listing(), now > 0 ? BigDecimal.valueOf(now) : null, PanelKind.INDICES, owner));
    }
}
