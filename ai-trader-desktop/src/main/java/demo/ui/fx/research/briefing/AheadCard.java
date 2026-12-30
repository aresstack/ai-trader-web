package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.briefing.UpcomingDates;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import demo.ui.fx.research.events.ReactionBars;
import javafx.geometry.HPos;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** What is due next, what the last report said and what the price usually did after one. */
final class AheadCard extends Card {
    private static final int MOST = 4, MOST_AGENDA = 6;

    private record Line(String what, String day, String until, String tooltip) {
    }

    private final GridPane dates = new GridPane();
    private final Label usual = Bits.wrapped("", "second");
    private final Label last = Bits.wrapped("", "second");
    private final ReactionBars bars = new ReactionBars();
    private final VBox reports = new VBox(5, last, usual, bars);
    private List<Line> shown = List.of();
    private List<PastReport> drawn;

    AheadCard(PageActions page) {
        super(BriefingCard.AHEAD, page);
        dates.setHgap(10);
        dates.setVgap(5);
        ColumnConstraints what = new ColumnConstraints(), until = new ColumnConstraints();
        what.setHgrow(Priority.ALWAYS);
        what.setMinWidth(40);
        until.setHalignment(HPos.RIGHT);
        dates.getColumnConstraints().setAll(what, until);
        content(dates, reports);
        details(PanelKind.EVENT_CALENDAR, "Alle Termine");
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[]{BriefingFacts.CALENDAR, BriefingFacts.REPORTS, BriefingFacts.PRICES};
    }

    @Override double usualHeight() {
        return 225;
    }

    @Override Answer fill(StockBriefing briefing) {
        LocalDate today = briefing.today();
        boolean index = briefing.subject().form() == SecurityForm.INDEX;
        List<Line> lines = index ? agenda(briefing, today) : dates(briefing.dates(), today);
        show(lines);
        EarningsRecord past = briefing.earnings();
        if (!past.reports().equals(drawn)) show(past, briefing.reactions(), today);
        if (lines.isEmpty()) {
            if (past.reports().isEmpty()) return Answer.none("Keine Termine bekannt", briefing.facts().fact(BriefingFacts.CALENDAR).problem());
            return Answer.of("Kein Termin bekannt");
        }
        if (index) return Answer.of(lines.getFirst().until().equals("heute") ? "Heute: " + lines.getFirst().what() : lines.getFirst().what() + " " + lines.getFirst().until());
        UpcomingDates.Date next = briefing.dates().dates().getFirst();
        String when = BriefingText.until(next.day(), today);
        return Answer.of(name(next.kind()) + (next.estimated() ? " voraussichtlich " : " ") + when, next.when(today));
    }

    private void show(EarningsRecord past, ReportReactions moves, LocalDate today) {
        drawn = past.reports();
        String newest = drawn.isEmpty() ? "" : last(drawn.getFirst(), today);
        last.setText(newest);
        if (!newest.isEmpty()) Bits.tip(last, drawn.getFirst().sentence());
        show(last, !newest.isEmpty());
        usual.setText(moves.text().isEmpty() ? "So bewegte sich der Kurs nach den letzten Zahlen" : moves.text());
        Bits.tip(usual, past.sentence().isEmpty() ? "Jeder Balken ist die Kursbewegung nach einem Bericht, in Prozent." : past.sentence());
        show(usual, !moves.isEmpty());
        bars.show(drawn, today);
        show(bars, !moves.isEmpty());
        show(reports, !newest.isEmpty() || !moves.isEmpty());
    }

    /** "Zuletzt am 4. Februar besser als erwartet, Kurs danach −3,1 %"; empty while nobody says how the figures were, the bars tell the rest. */
    static String last(PastReport report, LocalDate today) {
        if (report.verdict().isEmpty()) return "";
        return "Zuletzt am " + BriefingText.day(report.day(), today) + " " + report.verdict()
                + (report.reaction().isEmpty() ? "" : ", Kurs danach " + BriefingText.signed(report.reaction().getAsDouble()));
    }

    static String name(EventKind kind) {
        return switch (kind) {
            case EARNINGS_RELEASE -> "Quartalszahlen";
            case EX_DIVIDEND -> "Dividendenabschlag";
            case DIVIDEND_PAYMENT -> "Dividende wird gezahlt";
            case GENERAL_MEETING -> "Hauptversammlung";
            default -> kind.label();
        };
    }

    private static List<Line> dates(UpcomingDates dates, LocalDate today) {
        return dates.dates().stream().limit(MOST).map(date -> new Line(name(date.kind()), (date.estimated() ? "um den " : "") + BriefingText.day(date.day(), today),
                BriefingText.until(date.day(), today), explain(date, today))).toList();
    }

    private static String explain(UpcomingDates.Date date, LocalDate today) {
        List<String> parts = new ArrayList<>();
        parts.add(Bits.capital(date.when(today)));
        if (!date.detail().isBlank()) parts.add(date.detail());
        if (date.estimated()) parts.add("Geschätzt nach den letzten Jahren, der Tag ist noch nicht bestätigt.");
        switch (date.kind()) {
            case EX_DIVIDEND -> parts.add("Wer die Aktie an diesem Tag erst kauft, bekommt die Dividende nicht mehr. Der Kurs startet deshalb meist um diesen Betrag niedriger.");
            case EARNINGS_RELEASE -> parts.add("Die Firma sagt, was sie im letzten Quartal verdient hat. An diesem Tag bewegt sich der Kurs oft stark.");
            default -> { }
        }
        return String.join("\n", parts);
    }

    private static List<Line> agenda(StockBriefing briefing, LocalDate today) {
        List<Line> lines = new ArrayList<>();
        for (CalendarEntry entry : briefing.agenda(MOST_AGENDA)) {
            LocalDate day = entry.timing().date();
            String what = entry.details() instanceof EventDetails.Economic economic && !economic.title().isBlank() ? economic.title()
                    : entry.kind() == EventKind.EARNINGS_RELEASE ? "Zahlen von " + (entry.subject().name().isBlank() ? entry.subject().display() : entry.subject().name())
                    : entry.kind().label();
            lines.add(new Line(what, BriefingText.day(day, today), BriefingText.until(day, today), what + "\n" + BriefingText.day(day, today)));
        }
        return lines;
    }

    private void show(List<Line> next) {
        if (next.equals(shown)) return;
        shown = List.copyOf(next);
        dates.getChildren().clear();
        for (int i = 0; i < shown.size(); i++) {
            Line line = shown.get(i);
            Label what = Bits.tip(Bits.text(line.what()), line.tooltip());
            Label day = Bits.tip(Bits.whole(line.day(), "small"), line.tooltip());
            dates.addRow(i, what, day);
        }
        show(dates, !shown.isEmpty());
    }
}
