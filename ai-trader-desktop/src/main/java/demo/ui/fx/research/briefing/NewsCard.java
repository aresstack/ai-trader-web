package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.workspace.PanelKind;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The most important headlines, the heaviest first; a click opens the report. */
final class NewsCard extends Card {
    static final int MOST = 5;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMAN);

    /** @param text the headline as it is shown: in German as soon as it is known */
    private record Line(NewsRanking.Ranked entry, String text) {
        boolean translated() {
            return !text.equals(entry.headline());
        }
    }

    private final VBox list = new VBox(5);
    private List<Line> shown = List.of();
    private LocalDate dated;

    NewsCard(PageActions page) {
        super(BriefingCard.NEWS, page);
        content(list);
        details(PanelKind.NEWS, "Alle Nachrichten dazu");
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[]{BriefingFacts.NEWS};
    }

    @Override double usualHeight() {
        return 245;
    }

    @Override Answer fill(StockBriefing briefing) {
        List<NewsRanking.Ranked> news = briefing.news().stream().limit(MOST).toList();
        if (news.isEmpty()) return Answer.none("Keine Nachrichten zu diesem Wert", briefing.facts().fact(BriefingFacts.NEWS).problem());
        NewsInGerman german = page().desk().german();
        german.wish(news.stream().map(NewsRanking.Ranked::headline).toList());
        ZoneId zone = page().desk().clock().getZone();
        LocalDate today = briefing.now().atZone(zone).toLocalDate();
        List<Line> next = news.stream().map(entry -> new Line(entry, german.shown(entry.headline()))).toList();
        if (!next.equals(shown) || !today.equals(dated)) {
            shown = next;
            dated = today;
            List<Node> lines = new ArrayList<>();
            for (Line line : next) lines.add(line(line, zone, today));
            list.getChildren().setAll(lines);
        }
        return Answer.of("");
    }

    private Node line(Line shown, ZoneId zone, LocalDate today) {
        NewsRanking.Ranked entry = shown.entry();
        Label headline = Bits.text(shown.text(), "headline");
        headline.setWrapText(true);
        // Two lines are enough to know what it is about; the rest stands in the tooltip.
        headline.setMaxHeight(36);
        List<String> about = new ArrayList<>();
        about.add(when(entry, zone, today));
        if (entry.topic() != null) about.add(entry.topic().label());
        if (!entry.source().isBlank()) about.add(entry.source());
        VBox line = new VBox(1, headline, Bits.text(String.join(" · ", about), "small"));
        String tooltip = shown.text() + (shown.translated() ? "\nIm Original: " + entry.headline() : entry.german() ? "" : "\nDie Meldung gibt es nur auf Englisch.")
                + (entry.reports() < 1 ? "" : entry.reports() == 1 ? "\nNoch eine weitere Quelle berichtet darüber." : "\n" + entry.reports() + " weitere Quellen berichten darüber.");
        return Bits.tip(Bits.click(line, () -> page().read(entry.id(), entry.url())), tooltip);
    }

    static String when(NewsRanking.Ranked entry, ZoneId zone, LocalDate today) {
        if (entry.time() == null) return "";
        LocalDate day = entry.time().atZone(zone).toLocalDate();
        if (day.equals(today)) return CLOCK.format(entry.time().atZone(zone)) + " Uhr";
        return day.equals(today.minusDays(1)) ? "gestern" : DAY.format(day);
    }

    @Override String text() {
        return String.join("\n", shown.stream().map(Line::text).toList());
    }
}
