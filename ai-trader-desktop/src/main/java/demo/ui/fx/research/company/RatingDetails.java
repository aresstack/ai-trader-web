package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.analysts.RatingRow;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.CompanyFacts;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.OtherCall;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * What stands behind one rating: the reason in the agency's words, where it comes from, how often this house was right
 * and what it says about other shares. The text at the left and the rest at the right where there is room for both.
 */
final class RatingDetails extends VBox {
    /** Below this the text would become a narrow column and the names of the shares beside it would be cut. */
    private static final double BESIDE = 760;
    private static final int MOST_OTHERS = 5;

    private final CompanyPage page;
    private final Runnable again;
    private final Label title = Bits.wrapped("", "headline-strong");
    private final ProgressBar bar = new ProgressBar();
    private final HBox loading = new HBox(bar);
    private final Label trouble = Bits.wrapped("", "second");
    private final Button help = new Button("Verbinden");
    private final IconButton repeat = new IconButton(Icons.REFRESH, "Noch einmal versuchen");
    private final HBox missing = Bits.line(6, trouble, repeat, help);
    private final ReadingText reason = new ReadingText();
    private final Pairs facts = new Pairs();
    private final Label disclosure = Bits.wrapped("", "small");
    private final HBox conflicts = Bits.click(Bits.line(5, Icons.of(Icons.INFO, 14), Bits.text("Hinweis zu Interessenkonflikten", "small")), this::unfold);
    private final Label othersTitle = Bits.wrapped("", "part-title");
    private final VBox calls = new VBox(1), others = new VBox(4, othersTitle, calls);
    private final VBox left = new VBox(8, title, loading, missing, reason), right = new VBox(12, facts, new VBox(4, conflicts, disclosure), others);
    private List<OtherCall> listed;

    /** @param again reads the report once more */
    RatingDetails(CompanyPage page, Runnable again) {
        this.page = page;
        this.again = again;
        getStyleClass().add("rating-details");
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setPrefHeight(4);
        HBox.setHgrow(bar, Priority.ALWAYS);
        // As high as a short reason, so that the rows below move little when it arrives.
        loading.setMinHeight(54);
        loading.setPrefHeight(54);
        loading.getStyleClass().add("report-loading");
        repeat.setOnAction(event -> again.run());
        help.setMinWidth(USE_PREF_SIZE);
        help.setOnAction(event -> page.desk().context().connection().connect());
        HBox.setHgrow(trouble, Priority.SOMETIMES);
        Bits.show(disclosure, false);
        getChildren().add(new Beside(BESIDE, 0.6, 26, left, right));
    }

    /** @param explanation what counts as right at this provider; empty when it does not say */
    void show(RatingRow row, Reports.State state, String explanation, String currency, LocalDate today) {
        AnalystRating rating = row.rating();
        AnalystReport report = state instanceof Reports.Read read ? read.report() : null;
        title.setText(rating.note());
        Bits.show(title, !rating.note().isBlank());
        Bits.show(loading, state instanceof Reports.Loading);
        boolean told = report != null && !report.text().isEmpty();
        Bits.show(reason, told);
        if (told) reason.show(report.text());
        trouble(state, report);
        facts.show(facts(row, report, explanation, currency, today));
        String conflict = report == null ? "" : report.disclosure();
        disclosure.setText(conflict);
        Bits.show(conflicts, !conflict.isEmpty());
        Bits.show(disclosure, !conflict.isEmpty() && disclosure.isManaged());
        List<OtherCall> elsewhere = (report != null && !report.house().others().isEmpty() ? report.house() : row.house()).others().stream()
                .filter(call -> !call.share().isEmpty()).limit(MOST_OTHERS).toList();
        others(rating.house(), elsewhere);
    }

    private void unfold() {
        Bits.show(disclosure, !disclosure.isManaged());
    }

    private void trouble(Reports.State state, AnalystReport report) {
        boolean offline = state instanceof Reports.Failed && Offline.is(page.desk().context().connection());
        String text = switch (state) {
            case Reports.Failed failed -> offline ? "Die Begründung gibt es, sobald du mit dem Broker verbunden bist." : "Nicht verfügbar";
            case Reports.None none -> "Zu dieser Bewertung gibt es keinen Bericht.";
            case Reports.Read read -> report.text().isEmpty() ? "Zu dieser Bewertung steht keine Begründung da." : "";
            case Reports.Loading waiting -> "";
        };
        trouble.setText(text);
        trouble.setTooltip(state instanceof Reports.Failed failed && !offline ? Bits.tooltip(failed.reason()) : null);
        Bits.show(missing, !text.isEmpty());
        Bits.show(help, offline);
        Bits.show(repeat, !offline && (state instanceof Reports.Failed || state instanceof Reports.Read));
    }

    static List<CompanyFacts.Fact> facts(RatingRow row, AnalystReport report, String explanation, String currency, LocalDate today) {
        AnalystRating rating = row.rating();
        List<CompanyFacts.Fact> facts = new ArrayList<>();
        String source = report != null && !report.source().isBlank() ? report.source() : rating.house();
        if (!source.isBlank()) facts.add(new CompanyFacts.Fact("Quelle", source, ""));
        if (rating.date() != null) facts.add(new CompanyFacts.Fact("Zeitpunkt", RatingLine.when(rating, today), ""));
        String advice = RatingLine.advice(rating), wording = RatingLine.wording(rating);
        if (!advice.isEmpty()) facts.add(new CompanyFacts.Fact("Urteil", advice + (wording.isEmpty() ? "" : " („" + wording + "“)") + RatingLine.before(rating), ""));
        String target = RatingLine.target(row, currency);
        if (!target.isEmpty()) facts.add(new CompanyFacts.Fact("Kursziel", target, "So viel ist die Aktie nach Meinung dieses Hauses wert, meist auf zwölf Monate gesehen."));
        HouseRecord house = report != null && report.house().counted() ? report.house() : row.house();
        if (!house.counted()) return facts;
        String rate = house.hitRate() == null ? "" : BriefingText.number(house.hitRate(), 0) + " %";
        String counted = house.forecasts() == null ? "" : BriefingText.number(house.forecasts(), 0) + (house.forecasts() == 1 ? " Prognose" : " Prognosen");
        facts.add(new CompanyFacts.Fact("Trefferquote", rate.isEmpty() ? "noch keine, gezählt " + counted : rate + (counted.isEmpty() ? "" : " von " + counted), hitRate(explanation)));
        return facts;
    }

    static String hitRate(String explanation) {
        return "Wie viele Prognosen dieses Hauses eingetroffen sind.\n" + (explanation.isBlank() ? "comdirect erklärt nicht, wann eine Prognose als eingetroffen zählt." : explanation);
    }

    private void others(String house, List<OtherCall> next) {
        Bits.show(others, !next.isEmpty());
        if (next.equals(listed)) return;
        listed = next;
        othersTitle.setText(house.isBlank() ? "Weitere Analysen dieses Hauses" : "Weitere Analysen von " + house);
        calls.getChildren().setAll(next.stream().map(this::other).toList());
    }

    private Node other(OtherCall call) {
        Label day = Bits.whole(BriefingText.shortDay(call.date()), "small");
        Label share = Bits.text(call.share());
        HBox line = Bits.line(7, new Verdict(call.recommendation()), day, Bits.wide(share), Bits.whole(BriefingText.price(call.target(), call.currency()), "small"));
        line.getStyleClass().add("other-call");
        Bits.tip(line, call.title());
        return call.code().isEmpty() ? line : Bits.click(line, () -> page.go(call.code(), call.share()));
    }
}
