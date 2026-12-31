package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.DividendYears;
import com.aresstack.aitrader.application.briefing.FigureTable;
import com.aresstack.aitrader.application.briefing.UpcomingDates;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.events.EventKind;
import demo.ui.fx.research.briefing.Bits;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/** What the company has paid its shareholders, whether it can be relied on, and when it pays next. */
final class DividendTab extends TabContent {
    private static final double ROW = 27, HEAD = 24;
    /** As many years as the columns show without becoming a comb. */
    private static final int MOST_YEARS = 10;

    /** @param number place in the provider's list; two payments of one year may look the same */
    private record Payment(int number, String period, String amount, String yield, String day, String note) {
    }

    private final class Rows implements FoldList.Look<Payment> {
        @Override public Object key(Payment payment) {
            return payment.number();
        }

        @Override public Region line(Payment payment) {
            return new Line(plan, ROW, cells(payment).toArray(Node[]::new));
        }

        @Override public void fill(Region line, Payment payment) {
            ((Line) line).cells(cells(payment));
        }

        @Override public boolean opens(Payment payment) {
            return false;
        }

        @Override public String style(Payment payment) {
            return "plain";
        }

        @Override public Region details(Payment payment) {
            return new Region();
        }

        @Override public void fit(double width, List<Region> lines) {
            List<Line> all = new ArrayList<>(List.of(head));
            lines.forEach(line -> all.add((Line) line));
            int before = plan.layout();
            plan.measure(all);
            plan.fit(width);
            if (plan.layout() != before) Platform.runLater(head::requestLayout);
        }
    }

    private final ColumnPlan plan = new ColumnPlan(ColumnPlan.Column.words(0, 60, 180), ColumnPlan.Column.numbers(0, 60, 130), ColumnPlan.Column.numbers(1, 48, 110),
            ColumnPlan.Column.numbers(2, 60, 130), ColumnPlan.Column.words(3, 60, 260));
    private final Label answer = Bits.wrapped("", "card-answer");
    private final Label next = Bits.wrapped("", "second");
    private final VBox top = new VBox(3, answer, next);
    private final YearColumns columns = new YearColumns();
    private final VBox chart = new VBox(columns);
    private final Line head = new Line(plan, HEAD, Bits.text("Jahr", "column-name"), Bits.whole("Dividende", "column-name"),
            Bits.tip(Bits.whole("Rendite", "column-name"), "Die Dividende im Verhältnis zum Kurs, wie ein Zinssatz."), Bits.whole("Datum", "column-name"), Bits.text("", "column-name"));
    private final FoldList<Payment> payments = new FoldList<>(new Rows());
    private final ScrollPane root = sheet(new VBox(top, chart, head, payments));

    DividendTab(CompanyPage page) {
        super(CompanyTab.DIVIDENDS, page);
        root.setId("company-dividends");
        payments.setId("company-dividends-table");
        payments.setFocusTraversable(false);
        top.getStyleClass().add("tab-top");
        chart.getStyleClass().add("tab-chart");
        columns.setAccessibleText("Dividenden der letzten Jahre");
        head.getStyleClass().add("list-head");
    }

    @Override Region node() {
        return root;
    }

    @Override boolean show(CompanyAnswers answers) {
        DividendYears paid = answers.dividends();
        if (paid.sentence().isEmpty() && paid.isEmpty()) return false;
        answer.setText(paid.sentence());
        String ahead = ahead(answers);
        next.setText(ahead);
        Bits.show(next, !ahead.isEmpty());
        List<DividendYears.Paid> years = paid.years();
        years = years.subList(Math.max(0, years.size() - MOST_YEARS), years.size());
        columns.show(years.stream().map(year -> new YearColumns.Value(Integer.toString(year.year()), year.amount().doubleValue(),
                BriefingText.price(year.amount(), paid.currency()), false)).toList());
        Bits.show(chart, years.size() > 1);
        List<Payment> rows = rows(answers);
        payments.show(rows);
        Bits.show(head, !rows.isEmpty());
        Bits.show(payments, !rows.isEmpty());
        return true;
    }

    /** Every single payment, the newest first; without them the sums of the years. */
    private static List<Payment> rows(CompanyAnswers answers) {
        LocalDate today = answers.briefing().today();
        DividendYears paid = answers.dividends();
        List<DividendRecord> records = paid.payments();
        if (!records.isEmpty()) return IntStream.range(0, records.size()).mapToObj(i -> payment(records.size() - i, records.get(i), today)).toList();
        return paid.years().reversed().stream().map(year -> new Payment(year.year(), Integer.toString(year.year()), BriefingText.price(year.amount(), paid.currency()), "", "", "")).toList();
    }

    @Override List<Mark> marks(CompanyAnswers answers) {
        return rows(answers).stream().map(payment -> Mark.row("Dividende " + (payment.day().isEmpty() ? payment.period() : payment.day()), "Dividende " + payment.period() + ": " + payment.amount()
                + (payment.yield().isEmpty() ? "" : ", Rendite " + payment.yield()) + (payment.day().isEmpty() ? "" : ", am " + payment.day())
                + (payment.note().isEmpty() ? "" : ", " + payment.note()), payments, payment.number())).toList();
    }

    private static Payment payment(int number, DividendRecord record, LocalDate today) {
        return new Payment(number, record.period().isBlank() ? record.date() == null ? "" : Integer.toString(record.date().getYear()) : record.period(),
                BriefingText.price(record.amount(), record.currency()), record.yield() == null ? "" : BriefingText.number(record.yield(), 1) + " %",
                record.date() == null ? "" : BriefingText.shortDay(record.date()), record.date() != null && record.date().isAfter(today) && record.note().isBlank()
                ? "angekündigt" : record.note());
    }

    private static List<Node> cells(Payment payment) {
        return List.of(Bits.text(payment.period(), "list-name"), Bits.whole(payment.amount(), "figure-strong"), known(payment.yield()), known(payment.day()),
                Bits.text(payment.note(), "small"));
    }

    private static Label known(String text) {
        return text.isEmpty() ? Bits.whole(FigureTable.MISSING, "missing") : Bits.whole(text, "list-figure");
    }

    /** The day until which one has to hold the share, as people ask for it. */
    private static String ahead(CompanyAnswers answers) {
        LocalDate today = answers.briefing().today();
        UpcomingDates.Date day = answers.briefing().dates().of(EventKind.EX_DIVIDEND).orElse(null);
        if (day == null) return "";
        return "Die nächste bekommt, wer die Aktie vor dem " + BriefingText.day(day.day(), today) + " kauft" + (day.estimated() ? ". Der Tag ist geschätzt, noch nicht bestätigt." : ".");
    }

    @Override String what() {
        return "Dividenden";
    }

    @Override String none(CompanyAnswers answers) {
        return "Zu dieser Firma sind keine Dividenden bekannt.";
    }

    @Override BriefingFacts.Part<?> part() {
        return BriefingFacts.COMPANY;
    }

    @Override Origin origin(CompanyAnswers answers) {
        return answers.figuresFrom();
    }
}
