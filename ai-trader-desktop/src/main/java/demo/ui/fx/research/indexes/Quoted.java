package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.indexes.DayPrice;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.today.TodayText;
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
import java.time.LocalDate;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * What stands in one of the lists with a course and a change: an index, a company or a line of business. It stays the same
 * object while its days and its price change, so that a list only draws the cells anew that say something else.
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

    /**
     * @param isin tells it from all others; for a line of business a key of its own
     * @param home where its price is read; asked for only when nobody has stored its days
     */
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

    /** These days and no others, whatever was known before; null for none. */
    final void only(StockFacts facts) {
        stored.set(Stored.of(facts));
        price.set(DayPrice.of(facts));
    }

    /** The days and the price of another row. */
    final void like(Quoted other) {
        stored.set(other.stored.get());
        price.set(other.price.get());
    }

    final ReadOnlyObjectProperty<DayPrice> price() {
        return price.getReadOnlyProperty();
    }

    final void price(DayPrice now) {
        price.set(now);
    }

    /** The security and its venue as far as anybody has asked the broker for it. */
    Optional<Found> paper() {
        return facts() == null ? Optional.ofNullable(found) : Optional.of(new Found(StockInstruments.of(facts(), type()), facts().listing()));
    }

    /** @param paper null when the broker does not know the security */
    final void paper(Found paper) {
        found = paper;
        missing = paper == null;
    }

    /** Whether the broker has been asked and does not know it. */
    boolean missing() {
        return missing && facts() == null;
    }

    /** What the price is about, for whoever wants to know more. */
    String told(LocalDate today) {
        DayPrice now = price.get();
        if (!now.known()) return missing() ? "comdirect führt keinen Kurs dafür." : "Der Kurs wird noch gelesen.";
        String currency = paper().map(paper -> paper.listing().currency()).filter(sign -> sign.length() == 3 && !sign.startsWith("P")).orElse("");
        String amount = QuoteColumns.amount(now.price(), false) + (currency.isEmpty() ? "" : " " + currency);
        String before = Double.isNaN(now.change()) ? "" : "\nHandelstag davor: " + QuoteColumns.amount(now.price() / (1 + now.change() / 100), false);
        return amount + made("Schlusskurs", "Kurs", today) + before;
    }

    /** In a line of its own when the price was made, "Kurs von heute, 15:42 Uhr"; empty while nobody knows it. */
    final String made(String close, String running, LocalDate today) {
        DayPrice now = price.get();
        if (now.day() == null) return "";
        String ago = TodayText.ago(now.day(), today), day = ago.startsWith("am ") ? "vom " + ago.substring(3) : "von " + ago;
        return "\n" + (now.at() == null ? close + " " + day : running + " " + day + ", " + TodayText.time(now.at()) + " Uhr");
    }

    // ── What can be done with it ────────────────────────────────

    /** Null for what is no security. */
    InstrumentTransfer transfer() {
        return paper().map(paper -> InstrumentTransfer.of(paper.instrument(), paper.listing())).orElseGet(() -> InstrumentTransfer.byId(isin, name));
    }

    Optional<InstrumentActions.Target> target(Node owner) {
        double now = price.get().price();
        return paper().map(paper -> new InstrumentActions.Target(paper.instrument(), paper.listing(), now > 0 ? BigDecimal.valueOf(now) : null, PanelKind.INDICES, owner));
    }
}
