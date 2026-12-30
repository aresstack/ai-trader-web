package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.CompanyPortrait;
import com.aresstack.aitrader.application.briefing.PageCurrency;
import com.aresstack.aitrader.application.briefing.PriceRange;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.StaleData;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChangeBadge;
import demo.ui.fx.ui.IconButton;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * The top of the page: who this is and what the company does, what it costs, where that price stands within the past
 * year, and a small chart. In a wide window the three stand side by side, in a narrow one below each other.
 */
final class PageHead extends Region implements AutoCloseable {
    private static final double GAP = 22, WIDE = 940, MEDIUM = 520, CURVE = 126;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN);

    private final PageActions page;
    private final ZoneId zone;
    private final Label name = Bits.wrapped("", "page-name");
    private final Label industry = Bits.whole("", "chip");
    private final Hyperlink underlying = new Hyperlink();
    private final Label sentence = Bits.wrapped("", "portrait");
    private final IconButton chart, products, more;
    private final HBox tools;
    private final VBox who;
    private final Label price = Bits.whole("", "page-price");
    /** An index counts points: said small, the number needs the room. */
    private final Label points = Bits.whole("Punkte", "second");
    private final Label moved = Bits.whole("", "page-change");
    private final ChangeBadge badge = new ChangeBadge(moved);
    private final Label where = Bits.text("", "small");
    private final Label base = Bits.text("", "second");
    private final SpanBar year = new SpanBar();
    private final VBox worth;
    private final CurveBox curve;
    private Instrument instrument;
    private Listing listing;
    private StockBriefing briefing;
    /** The running price where the user looks at the security; null until there is one. */
    private MarketDataSnapshot running;

    PageHead(PageActions page) {
        this.page = page;
        zone = page.desk().clock().getZone();
        getStyleClass().add("page-head");
        chart = AdvisorMay.press(new IconButton(Icons.CANDLES, "Chart öffnen"));
        chart.setId("briefing-chart");
        chart.setOnAction(event -> page.open(PanelKind.CHART));
        products = AdvisorMay.press(new IconButton(Icons.WARRANT, "Optionsscheine auf diesen Wert suchen"));
        products.setId("briefing-warrants");
        products.setOnAction(event -> page.open(PanelKind.WARRANTS));
        more = new IconButton(Icons.MORE, "Was kann ich mit diesem Wert tun?");
        more.setId("briefing-more");
        more.setOnAction(event -> {
            var at = more.localToScreen(0, more.getHeight() + 2);
            if (at != null) target().ifPresent(target -> InstrumentActions.show(page.desk().context().research(), target, at.getX(), at.getY()));
        });
        AdvisorMay.open(more, () -> target().flatMap(target -> page.desk().context().research().find(InstrumentActions.class).map(actions -> actions.items(target))).orElse(List.of()));
        underlying.getStyleClass().add("underlying");
        underlying.setOnAction(event -> {
            Instrument company = briefing == null ? null : briefing.subject().company();
            if (company != null) page.go(company);
        });
        tools = Bits.line(4, industry, underlying, chart, products, more);
        who = new VBox(5, name, tools, sentence);
        who.setMinWidth(0);
        HBox amount = Bits.line(10, Bits.line(5, price, points), badge);
        worth = new VBox(3, amount, where, base, year);
        VBox.setMargin(year, new Insets(4, 0, 0, 0));
        worth.setAlignment(Pos.TOP_LEFT);
        curve = new CurveBox(page.desk());
        getChildren().addAll(who, worth, curve);
        for (Region part : List.of(industry, underlying, base, points)) Card.show(part, false);
    }

    private Optional<InstrumentActions.Target> target() {
        if (instrument == null) return Optional.empty();
        return Optional.of(new InstrumentActions.Target(instrument, listing, costs(), PanelKind.STOCK_BRIEFING, more));
    }

    /**
     * What this very security costs at its venue, for an order or an alarm. The page tells the story of the share at its
     * home market: the price of that one is not the price of a product on it, nor of the same share at another exchange.
     */
    private BigDecimal costs() {
        if (running != null && running.last().isPresent()) return running.last().get().price();
        return briefing != null && briefing.subject().form() != SecurityForm.DERIVATIVE && briefing.subject().atHome() ? briefing.price() : null;
    }

    /** The security right after it was chosen, before anything else is known about it. */
    void begin(Instrument next, Listing at) {
        boolean other = instrument == null || !instrument.id().equals(next.id());
        if (other || !Objects.equals(listing, at)) running = null;
        instrument = next;
        listing = at;
        curve.follow(at);
        if (!other) return;
        briefing = null;
        name.setText(next.name());
        sentence.setText("");
        price.setText("");
        moved.setText("");
        badge.setVisible(false);
        where.setText("");
        for (Region part : List.of(industry, underlying, base, year, points)) Card.show(part, false);
        curve.show(null);
    }

    /** @param own the running price of the venue the user looks at; null without one */
    void show(StockBriefing next, MarketDataSnapshot own) {
        briefing = next;
        Subject subject = next.subject();
        Instrument company = subject.company() == null ? subject.instrument() : subject.company();
        BriefingDesk desk = page.desk();
        String branch = subject.form() == SecurityForm.STOCK || subject.form() == SecurityForm.DERIVATIVE ? desk.directory().industryOf(company.isin()) : "";
        boolean product = subject.form() == SecurityForm.DERIVATIVE;
        industry.setText(product ? kind(desk.link(subject.instrument())) : !branch.isBlank() ? branch : subject.form() == SecurityForm.STOCK ? "" : subject.form().label());
        industry.setTooltip(Card.tip(product || branch.isBlank() ? "Art des Wertpapiers" : "Die Branche der Firma"));
        Card.show(industry, !industry.getText().isBlank());
        boolean linked = product && subject.company() != null;
        underlying.setText(linked ? "auf " + company.name() : "");
        underlying.setTooltip(Card.tip(linked ? "Zur Aktie dahinter: " + company.name() : ""));
        Card.show(underlying, linked);
        Card.show(products, !product && subject.form() != SecurityForm.OTHER);
        sentence.setText(portrait(next, company));
        Card.show(sentence, !sentence.getText().isBlank());
        price(own);
        range(next, linked ? company : null);
        curve.show(next);
        requestLayout();
    }

    /** What the product is called among traders, as far as its terms are known. */
    private static String kind(ProductLink link) {
        return link.type() == ProductType.UNKNOWN ? SecurityForm.DERIVATIVE.label() : link.type().label();
    }

    private String portrait(StockBriefing next, Instrument company) {
        return CompanyPortrait.of(page.desk().directory().of(company.isin()).orElse(null), next.profile().orElse(null));
    }

    /** The price at the user's venue; until it arrives, the last close known on this computer. */
    void price(MarketDataSnapshot own) {
        running = own;
        boolean live = own != null && own.last().isPresent();
        boolean online = page.desk().context().connection().state() == ConnectionController.State.CONNECTED;
        if (live) {
            MarketDataSnapshot.Quote last = own.last().get();
            BigDecimal before = own.previousClose().orElse(null);
            String currency = listing == null ? "" : listing.currency();
            price.setText(BriefingText.price(last.price(), instrument.isIndex() ? "" : currency));
            change(before == null || before.signum() <= 0 ? null : last.price().subtract(before), before, currency);
            // An index counts points, which already stand behind its price.
            String at = listing == null ? "" : instrument.isIndex() ? listing.venue() : InstrumentText.venue(listing);
            where.setText(at + (last.time() == null ? "" : " · " + when(last.time())));
        } else if (briefing != null && briefing.price() != null && briefing.subject().form() != SecurityForm.DERIVATIVE) {
            price.setText(BriefingText.price(briefing.price(), instrument.isIndex() ? "" : briefing.currency()));
            BigDecimal last = briefing.bars().size() < 2 ? null : briefing.bars().get(briefing.bars().size() - 2).close();
            change(last == null ? null : briefing.price().subtract(last), last, briefing.currency());
            LocalDate day = briefing.bars().isEmpty() ? null : briefing.bars().getLast().session();
            where.setText((briefing.subject().home().label() + (day == null ? "" : " · Schlusskurs " + (day.equals(briefing.today()) ? "von heute" : "vom " + BriefingText.day(day, briefing.today())))));
        }
        Card.show(points, instrument != null && instrument.isIndex() && !price.getText().isBlank());
        StaleData.mark(worth, !online);
        curve.price(own);
    }

    private void change(BigDecimal by, BigDecimal before, String currency) {
        badge.setVisible(by != null);
        if (by == null) return;
        double percent = by.doubleValue() / before.doubleValue() * 100;
        badge.show(by.signum());
        moved.setText(BriefingText.signed(percent));
        moved.setTooltip(Card.tip((by.signum() > 0 ? "+" : "") + BriefingText.price(by, currency) + " gegenüber dem Schluss am Vortag von " + BriefingText.price(before, currency)));
    }

    private String when(Instant at) {
        LocalDate day = at.atZone(zone).toLocalDate(), today = page.desk().clock().instant().atZone(zone).toLocalDate();
        String time = CLOCK.format(at.atZone(zone)) + " Uhr";
        return day.equals(today) ? time : BriefingText.day(day, today) + ", " + time;
    }

    /** @param of the underlying whose range this is on the page of a product; null when the page's own */
    private void range(StockBriefing next, Instrument of) {
        PageCurrency money = page.currency();
        PriceRange range = next.range().map(known -> money.shown(known, next.today())).orElse(null);
        BigDecimal now = money.price();
        boolean known = range != null && now != null && range.high().compareTo(range.low()) > 0;
        Card.show(year, known);
        Card.show(base, of != null && now != null);
        if (of != null && now != null) base.setText(of.name() + " " + BriefingText.price(now, money.currency()) + next.move().map(move -> ", " + BriefingText.signed(move.percent())).orElse(""));
        if (!known) return;
        double below = range.belowHigh(now), above = range.aboveLow(now);
        String place = below < 0.5 ? "am Hoch" : above < 0.5 ? "am Tief" : BriefingText.percent(below) + " unter dem Hoch";
        year.show(range.low().doubleValue(), range.high().doubleValue(), List.of(new SpanBar.Mark(now.doubleValue(), place, true, "price"),
                new SpanBar.Mark(range.low().doubleValue(), BriefingText.price(range.low(), ""), false, "end"),
                new SpanBar.Mark(range.high().doubleValue(), BriefingText.price(range.high(), money.currency()), false, "end")));
        List<String> said = new ArrayList<>();
        said.add((range.wholeYear(next.today()) ? "Die letzten 52 Wochen" : "Seit " + BriefingText.day(range.since(), next.today())) + (of == null ? "" : " von " + of.name()));
        said.add("Höchster Kurs " + BriefingText.price(range.high(), money.currency()) + " am " + BriefingText.day(range.highOn(), next.today()) + ", heute " + BriefingText.percent(below) + " darunter");
        said.add("Tiefster Kurs " + BriefingText.price(range.low(), money.currency()) + " am " + BriefingText.day(range.lowOn(), next.today()) + ", heute " + BriefingText.percent(above) + " darüber");
        if (money.abroad()) said.add("Kurse der " + next.subject().home().label() + ", umgerechnet zum heutigen Wechselkurs");
        Bits.tip(year, String.join("\n", said));
    }

    CurveBox curve() {
        return curve;
    }

    /** What stands here in words, for an advisor. */
    String text() {
        List<String> parts = new ArrayList<>();
        parts.add(name.getText());
        if (!price.getText().isBlank()) parts.add(price.getText() + (moved.getText().isBlank() ? "" : " (" + moved.getText() + ")"));
        if (!sentence.getText().isBlank()) parts.add(sentence.getText());
        return String.join(", ", parts);
    }

    // ── Layout ────────────────────────────────────────────────

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    private double inner(double width) {
        return width - snappedLeftInset() - snappedRightInset();
    }

    @Override protected double computePrefHeight(double width) {
        double room = inner(width > 0 ? width : getWidth());
        double height;
        if (room >= WIDE) height = Math.max(CURVE, Math.max(who.prefHeight(whoWidth(room)), worth.prefHeight(worthWidth(room))));
        else if (room >= MEDIUM) height = Math.max(CURVE + 20, who.prefHeight(half(room)) + 10 + worth.prefHeight(half(room)));
        else height = who.prefHeight(room) + 10 + worth.prefHeight(room) + 10 + CURVE;
        return Math.ceil(height) + snappedTopInset() + snappedBottomInset();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    private static double whoWidth(double room) {
        return Math.floor((room - 2 * GAP) * 0.38);
    }

    private static double worthWidth(double room) {
        return Math.floor((room - 2 * GAP) * 0.25);
    }

    private static double half(double room) {
        return Math.floor((room - GAP) * 0.5);
    }

    @Override protected void layoutChildren() {
        double x = snappedLeftInset(), y = snappedTopInset(), room = inner(getWidth()), height = getHeight() - y - snappedBottomInset();
        if (room >= WIDE) {
            double first = whoWidth(room), second = worthWidth(room);
            who.resizeRelocate(x, y, first, height);
            worth.resizeRelocate(x + first + GAP, y, second, height);
            curve.resizeRelocate(x + first + second + 2 * GAP, y, room - first - second - 2 * GAP, height);
        } else if (room >= MEDIUM) {
            double left = half(room), tall = who.prefHeight(left);
            who.resizeRelocate(x, y, left, tall);
            worth.resizeRelocate(x, y + tall + 10, left, height - tall - 10);
            curve.resizeRelocate(x + left + GAP, y, room - left - GAP, height);
        } else {
            double first = who.prefHeight(room), second = worth.prefHeight(room);
            who.resizeRelocate(x, y, room, first);
            worth.resizeRelocate(x, y + first + 10, room, second);
            curve.resizeRelocate(x, y + first + second + 20, room, Math.max(60, height - first - second - 20));
        }
    }

    @Override public void close() {
        curve.close();
    }
}
