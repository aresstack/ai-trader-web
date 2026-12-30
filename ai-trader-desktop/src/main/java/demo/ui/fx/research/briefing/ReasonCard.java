package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.MoveComparison;
import com.aresstack.aitrader.application.briefing.MoveReasons;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Why the price moves: what happened, and whether the security moves alone or along with its industry and its market. */
final class ReasonCard extends Card {
    private static final int FURTHER = 2;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d. MMMM, HH:mm", Locale.GERMAN);

    /** One thing that happened, as a line of its own. */
    private record Event(MoveReasons.Kind kind, String text, String tooltip, String newsId, String url) {
        boolean readable() {
            return !newsId.isEmpty() || !url.isEmpty();
        }
    }

    private final Label beside = Bits.wrapped("", "second");
    private final MoveBars bars = new MoveBars();
    private final VBox events = new VBox(3);
    private List<Event> shown = List.of();

    ReasonCard(PageActions page) {
        super(BriefingCard.REASON, page);
        content(beside, bars, events);
        details(PanelKind.NEWS, "Alle Nachrichten dazu");
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[]{BriefingFacts.PRICES, BriefingFacts.MARKET, BriefingFacts.NEWS, BriefingFacts.CALENDAR, BriefingFacts.ANALYSTS};
    }

    @Override double usualHeight() {
        return 215;
    }

    @Override Answer fill(StockBriefing briefing) {
        List<StockBriefing.Explanation> explanations = briefing.explanations();
        if (explanations.isEmpty()) return Answer.none("Noch kein Kurs bekannt", briefing.facts().fact(BriefingFacts.PRICES).problem());
        StockBriefing.Explanation now = explanations.getFirst();
        MoveComparison moved = now.comparison();
        List<MoveBars.Row> rows = rows(briefing, now);
        bars.show(rows);
        // A bar alone compares nothing; its number stands in the line above.
        show(bars, rows.size() > 1);
        String day = Bits.capital(BriefingText.session(now.move().session(), briefing.today()));
        boolean quiet = moved.verdict() == MoveComparison.Verdict.QUIET;
        beside.setText((quiet ? day + " " + BriefingText.signed(moved.own()) : day + ": " + Bits.small(moved.text()))
                + (moved.size().isEmpty() ? "" : ", " + moved.size()));
        // Before everything has been looked through, nobody can say that there is no reason.
        boolean searching = now.reasons().isEmpty() && !quiet
                && briefing.facts().loadingAny(BriefingFacts.NEWS, BriefingFacts.CALENDAR, BriefingFacts.ANALYSTS);
        ZoneId zone = page().desk().clock().getZone();
        List<Event> further = new ArrayList<>();
        now.reasons().stream().skip(1).limit(FURTHER).forEach(reason -> further.add(event(reason, said(reason), zone)));
        if (explanations.size() > 1) further.add(earlier(explanations.get(1), briefing, zone));
        show(further);
        if (now.reasons().isEmpty()) onAnswer(null);
        else {
            Event first = event(now.reasons().getFirst(), "", zone);
            onAnswer(first.readable() ? () -> page().read(first.newsId(), first.url()) : null);
        }
        String reason = searching ? "Sucht nach dem Anlass …" : reason(now);
        String since = now.reasons().isEmpty() ? "" : when(now.reasons().getFirst().at(), zone);
        return Answer.of(reason.isEmpty() ? moved.text() : reason, since + now.searched());
    }

    private static List<MoveBars.Row> rows(StockBriefing briefing, StockBriefing.Explanation now) {
        MoveComparison moved = now.comparison();
        Instrument company = briefing.subject().company();
        List<MoveBars.Row> rows = new ArrayList<>();
        rows.add(new MoveBars.Row((company == null ? briefing.subject().instrument() : company).name(), moved.own(), true, ""));
        if (moved.sector() != null) rows.add(new MoveBars.Row(now.sector(), moved.sector(), false, "Die Branche: Durchschnitt aus " + now.peers() + " ähnlichen Werten"));
        if (moved.market() != null) rows.add(new MoveBars.Row(now.market(), moved.market(), false, "Der ganze Markt, gemessen am " + now.market()));
        return rows;
    }

    /** The likeliest reason, or that there is none. */
    private String reason(StockBriefing.Explanation explained) {
        return explained.reasons().isEmpty() ? explained.reason() : said(explained.reasons().getFirst());
    }

    /** What happened; a foreign headline in German as soon as that is known. */
    private String said(MoveReasons.Reason reason) {
        if (reason.kind() != MoveReasons.Kind.NEWS) return reason.text();
        NewsInGerman german = page().desk().german();
        german.wish(List.of(reason.text()));
        return german.shown(reason.text());
    }

    /** A quiet day after a loud one: the loud one is what people still talk about. */
    private Event earlier(StockBriefing.Explanation loud, StockBriefing briefing, ZoneId zone) {
        String text = Bits.capital(BriefingText.session(loud.move().session(), briefing.today())) + " " + BriefingText.signed(loud.move().percent())
                + (loud.reason().isEmpty() ? "" : ": " + reason(loud));
        if (loud.reasons().isEmpty()) return new Event(MoveReasons.Kind.NEWS, text, loud.searched(), "", "");
        return event(loud.reasons().getFirst(), text, zone);
    }

    private static Event event(MoveReasons.Reason reason, String text, ZoneId zone) {
        return new Event(reason.kind(), text, when(reason.at(), zone), reason.newsId(), reason.url());
    }

    private static String when(Instant at, ZoneId zone) {
        return at == null ? "" : "Bekannt seit " + TIME.format(at.atZone(zone)) + " Uhr.\n";
    }

    private void show(List<Event> next) {
        if (next.equals(shown)) return;
        shown = List.copyOf(next);
        List<Node> lines = new ArrayList<>();
        for (Event event : shown) {
            HBox line = Bits.line(6, Bits.symbol(icon(event.kind())), Bits.wide(Bits.wrapped(event.text())));
            Bits.tip(line, event.tooltip().strip());
            lines.add(event.readable() ? Bits.click(line, () -> page().read(event.newsId(), event.url())) : line);
        }
        events.getChildren().setAll(lines);
        show(events, !lines.isEmpty());
    }

    static String icon(MoveReasons.Kind kind) {
        return switch (kind) {
            case REPORT -> Icons.BAR_CHART;
            case DIVIDEND -> Icons.WALLET;
            case ANALYST -> Icons.ANALYST;
            case NEWS -> Icons.NEWS;
            case MEMBERS -> Icons.SECTOR;
        };
    }
}
