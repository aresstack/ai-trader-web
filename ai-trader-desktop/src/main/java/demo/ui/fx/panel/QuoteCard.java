package demo.ui.fx.panel;

import com.aresstack.aitrader.application.exchanges.QuoteFacts;
import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.application.exchanges.VenueNow;
import com.aresstack.aitrader.application.exchanges.VenueText;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import demo.ui.fx.research.product.ProductView;
import demo.ui.fx.ui.ChangeBadge;
import demo.ui.fx.ui.FitColumn;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.PriceGlow;
import demo.ui.fx.ui.RangeBar;
import demo.ui.fx.ui.TextWidths;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * The price of one security in one look: what it is worth, what it has moved, what buying and selling would cost, where it lies
 * between its lowest and its highest price of the day and the year, and whether more is traded than usual. In a low window the
 * less important lines leave.
 */
final class QuoteCard extends StackPane {
    private static final PseudoClass NARROW = PseudoClass.getPseudoClass("narrow");
    /** Below this width the price is written smaller, so that an index with five digits still stands beside its change. */
    private static final double SLIM = 280;
    /** How far the lines move apart where the window is higher than they need. */
    private static final double AIR = 6;

    private final Label price = new Label(), percent = new Label(), change = new Label();
    private final PriceGlow light = new PriceGlow(price);
    private final ChangeBadge badge = new ChangeBadge(percent);
    private final Tooltip meaning = new Tooltip();
    private final QuoteBand band = new QuoteBand();
    private final VenueWords words = new VenueWords("quote");
    private final SpanRow day = new SpanRow("quote-day"), year = new SpanRow("quote-year");
    private final VolumeRow volume = new VolumeRow();
    private final Label euros = value("quote-euros"), before = value("quote-before"), open = value("quote-open");
    private final HBox euroRow, openRow, opening = new HBox(8, plain("Eröffnung"), open);
    private final FitColumn column = new FitColumn(AIR);

    /**
     * @param underlying the line about the share behind a warrant
     * @param product    how much time and movement the warrant still needs
     */
    QuoteCard(UnderlyingRow underlying, ProductView product) {
        getStyleClass().add("quote-card");
        price.setId("quote-price");
        price.getStyleClass().add("quote-price");
        price.setMinWidth(USE_PREF_SIZE);
        percent.setId("quote-change");
        change.setId("quote-change-money");
        change.getStyleClass().add("caption");
        Tooltip.install(light, meaning);
        Tooltip.install(badge, new Tooltip("Veränderung seit dem Schluss des Handelstags davor"));
        FitRow head = new FitRow(10);
        head.getChildren().addAll(light, badge, head.givesWay(change, 10));
        head.getStyleClass().add("quote-head");
        head.setAlignment(Pos.CENTER_LEFT);
        euroRow = row(caption("In Euro"), euros);
        FitRow opened = new FitRow(8);
        opening.setAlignment(Pos.CENTER_LEFT);
        opened.getChildren().addAll(caption("Vortag"), before, spring(), opened.givesWay(opening, 8));
        openRow = styled(opened);
        Tooltip.install(euroRow, new Tooltip("Der letzte Kurs, umgerechnet zum Wechselkurs von jetzt"));
        band.explain("Spanne: der Abstand zwischen Geld und Brief. So viel verlierst du je Stück, wenn du kaufst und sofort wieder verkaufst.");
        for (Node part : new Node[] {band, words}) part.managedProperty().bind(part.visibleProperty());
        column.add(head).add(band).add(words, 1).add(words.hint(), 3).add(underlying, 2).add(product, 6).add(day, 4).add(volume, 5).add(year, 7).add(euroRow, 8).add(openRow, 9);
        getChildren().add(column);
        widthProperty().addListener((observable, former, width) -> pseudoClassStateChanged(NARROW, width.doubleValue() < SLIM));
    }

    QuoteBand band() {
        return band;
    }

    /**
     * @param quote  as the venue has sent it
     * @param said   what there is to say about the venue, see {@link VenueNow}
     * @param inEuro the price in euros; empty when it is one already or no rate is known
     */
    void show(Instrument instrument, MarketDataSnapshot quote, QuoteFacts facts, VenueNow said, Optional<String> inEuro) {
        String currency = instrument.isIndex() ? "" : quote.listing().currency();
        price.setText(facts.price().map(value -> each(value, currency)).orElse(QuoteText.MISSING));
        light.price(quote.listing().id(), facts.price().orElse(null), facts.at().orElse(null));
        meaning.setText(facts.traded() || facts.price().isEmpty() ? "Letzter Kurs, zu dem hier gehandelt wurde" : "Geldkurs: So viel bringt der Verkauf je Stück gerade.");
        write(badge, percent, facts);
        change.setText(facts.change().map(value -> (value.signum() > 0 ? "+" : value.signum() < 0 ? "−" : "") + each(value.abs(), currency)).orElse(""));
        // Nobody buys or sells an index itself.
        band.setVisible(quote.bid().isPresent() || quote.ask().isPresent());
        band.show(quote.listing(), quote.bid(), quote.ask());
        // That an exchange is open goes without saying; whether an issuer quotes does not.
        boolean worth = band.isVisible() && !said.words().isEmpty() && (said.direct() || !said.quoting() || !said.hint().isEmpty());
        words.setVisible(worth);
        words.show(worth ? said : null);
        day.show(facts.day(), facts.price());
        year.show(facts.year(), facts.price());
        SpanRow.align(day, year);
        volume.show(facts);
        euros.setText(inEuro.orElse(""));
        shown(euroRow, inEuro.isPresent());
        before.setText(facts.before().map(QuoteText::price).orElse(QuoteText.MISSING));
        open.setText(facts.open().map(QuoteText::price).orElse(""));
        shown(opening, facts.open().isPresent());
        shown(openRow, facts.before().isPresent() || facts.open().isPresent());
    }

    /** The change of a price as its sign and its percentage; nothing at all while one of both prices is missing. */
    static void write(ChangeBadge badge, Label percent, QuoteFacts facts) {
        Optional<BigDecimal> moved = facts.changePercent();
        badge.setVisible(moved.isPresent());
        moved.ifPresent(value -> {
            badge.show(UnderlyingRow.direction(value));
            percent.setText(QuoteText.percent(value.abs()));
        });
    }

    private static String each(BigDecimal price, String currency) {
        return currency.isEmpty() ? QuoteText.price(price) : VenueText.each(price, currency);
    }

    private static void shown(Node row, boolean on) {
        row.setManaged(on);
        row.setVisible(on);
    }

    private static HBox row(Node... parts) {
        return styled(new HBox(8, parts));
    }

    private static HBox styled(HBox row) {
        row.getStyleClass().add("quote-row");
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** The name of a line; all of them end at the same place. */
    private static Label caption(String text) {
        Label caption = plain(text);
        caption.getStyleClass().add("quote-name");
        return caption;
    }

    private static Label plain(String text) {
        Label caption = new Label(text);
        caption.getStyleClass().add("caption");
        caption.setMinWidth(USE_PREF_SIZE);
        return caption;
    }

    private static Label value(String id) {
        Label value = new Label();
        value.setId(id);
        value.setMinWidth(USE_PREF_SIZE);
        return value;
    }

    private static Region spring() {
        Region spring = new Region();
        HBox.setHgrow(spring, Priority.ALWAYS);
        return spring;
    }

    /** Where the price lies between the lowest and the highest one of a time. */
    private static final class SpanRow extends HBox {
        private final Label name = caption(""), low, high;
        private final RangeBar bar = new RangeBar();
        private final Tooltip tip = new Tooltip();

        SpanRow(String id) {
            super(8);
            getStyleClass().add("quote-row");
            setAlignment(Pos.CENTER_LEFT);
            setId(id);
            low = value(id + "-low");
            high = value(id + "-high");
            low.setAlignment(Pos.CENTER_RIGHT);
            bar.setMinWidth(0);
            HBox.setHgrow(bar, Priority.ALWAYS);
            getChildren().addAll(name, low, bar, high);
            Tooltip.install(this, tip);
        }

        void show(Optional<QuoteFacts.Span> span, Optional<BigDecimal> price) {
            shown(this, span.isPresent());
            span.ifPresent(now -> {
                name.setText(now.name());
                low.setText(QuoteText.price(now.low()));
                high.setText(QuoteText.price(now.high()));
                tip.setText(now.words());
                if (price.isPresent()) bar.set(now.low().doubleValue(), price.get().doubleValue(), now.high().doubleValue());
                else bar.clear();
            });
        }

        /** Bars below each other begin and end at the same place. */
        static void align(SpanRow one, SpanRow other) {
            for (Label[] pair : new Label[][] {{one.low, other.low}, {one.high, other.high}}) {
                double wide = Math.max(one.isManaged() ? width(pair[0]) : 0, other.isManaged() ? width(pair[1]) : 0);
                for (Label each : pair) each.setMinWidth(wide);
            }
        }

        private static double width(Label label) {
            return TextWidths.of(label.getText(), label.getFont()) + 1;
        }
    }

    /** How many pieces were traded, and whether that is much. Where it gets tight the comparison is said in fewer words. */
    private static final class VolumeRow extends HBox {
        private final Label name = caption("Volumen"), pieces = value("quote-pieces"), pace = value("quote-pace");
        private final Tooltip tip = new Tooltip();
        private String full = "", brief = "";

        VolumeRow() {
            super(8);
            getStyleClass().add("quote-row");
            setAlignment(Pos.CENTER_LEFT);
            pace.getStyleClass().add("caption");
            pace.setMinWidth(0);
            getChildren().addAll(name, pieces, pace);
            Tooltip.install(this, tip);
        }

        void show(QuoteFacts facts) {
            shown(this, facts.pieces().isPresent());
            pieces.setText(facts.pieces().map(count -> QuoteText.volume(count) + " Stück").orElse(""));
            full = facts.pace();
            brief = full.replace(" so viel wie üblich", " so viel");
            tip.setText(facts.pieces().map(count -> facts.day().map(QuoteFacts.Span::name).orElse("Heute") + " wurden hier " + QuoteText.pieces(count) + " Stück gehandelt"
                    + (full.isEmpty() ? "." : ", " + full + ".\nVerglichen mit den letzten Handelstagen zur selben Uhrzeit.")).orElse(""));
            fit();
        }

        private void fit() {
            double room = getWidth() - getInsets().getLeft() - getInsets().getRight() - Math.max(name.minWidth(-1), name.prefWidth(-1)) - pieces.prefWidth(-1) - 2 * getSpacing();
            String text = getWidth() <= 0 || TextWidths.of(full, pace.getFont()) <= room ? full : TextWidths.of(brief, pace.getFont()) <= room ? brief : "";
            if (!text.equals(pace.getText())) pace.setText(text);
        }

        @Override protected void layoutChildren() {
            fit();
            super.layoutChildren();
        }
    }
}
