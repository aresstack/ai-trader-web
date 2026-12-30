package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.briefing.Assessment;
import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingDigest;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.CompanyPortrait;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.briefing.Subject;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BinaryOperator;

/**
 * Three points for the share and three against it, each with the number it stands on. The program derives them from the
 * figures; an advisor may write them anew, and what he wrote is kept.
 */
final class StrengthsCard extends Card {
    private static final String BRIEF = "Du bist Handelsberater eines Privatanlegers, der Aktien erst kennenlernt. Du schreibst einfaches Deutsch, "
            + "ohne Fachwörter und ohne Übertreibung, und stützt dich nur auf die Angaben, die du bekommst.";

    private final VBox good = new VBox(6), bad = new VBox(6);
    private final HBox columns = new HBox(14, good, bad);
    private final Label author = Bits.wrapped("", "small");
    private final BinaryOperator<String> model;
    private final IconButton ask;
    private final ChangeListener<String> rewritten = (property, before, key) -> rewritten(key);
    private Assessment shown;
    private StockBriefing briefing;
    /** The security an advisor is writing about right now; null when none is. */
    private String writing;
    private String failure = "";
    private boolean closed;

    /** @param model the advisor: takes his brief and the question, blocks, and throws with a sentence for the user */
    StrengthsCard(PageActions page, BinaryOperator<String> model) {
        super(BriefingCard.STRENGTHS, page);
        this.model = model;
        for (VBox column : List.of(good, bad)) {
            HBox.setHgrow(column, Priority.ALWAYS);
            column.setPrefWidth(120);
            column.setMinWidth(0);
        }
        content(columns, author);
        ask = tool(Icons.CHAT, "Von einem Berater schreiben lassen", this::write);
        ask.setId(getId() + "-ask");
        page.desk().writtenForProperty().addListener(rewritten);
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[]{BriefingFacts.COMPANY, BriefingFacts.PRICES, BriefingFacts.ANALYSTS};
    }

    @Override double usualHeight() {
        return 235;
    }

    @Override Answer fill(StockBriefing next) {
        if (briefing != null && !briefing.subject().key().equals(next.subject().key())) failure = "";
        briefing = next;
        String key = next.subject().key();
        boolean busy = key.equals(writing);
        ask.setDisable(busy);
        Assessment written = page().desk().written(key).orElse(null);
        Assessment points = written == null ? next.assessment() : written;
        if (points.isEmpty()) {
            if (busy) return Answer.of("Der Berater schreibt …");
            return Answer.none("Zu wenig bekannt", "Es fehlen Geschäftszahlen und Einschätzungen, aus denen sich etwas ableiten ließe.");
        }
        if (!points.equals(shown)) {
            shown = points;
            fill(good, "Dafür", points.strengths(), "good");
            fill(bad, "Dagegen", points.weaknesses(), "bad");
        }
        author.setText(busy ? "Der Berater schreibt …" : !failure.isEmpty() ? failure : written == null ? "" : "Geschrieben vom " + written.author()
                + (written.at() == null ? "" : " am " + BriefingText.day(written.at().atZone(zone()).toLocalDate(), next.now().atZone(zone()).toLocalDate())));
        show(author, !author.getText().isEmpty());
        Bits.tip(columns, written == null ? "Aus den Geschäftszahlen, dem Kurs und den Einschätzungen der Analysten berechnet" : "Vom Berater geschrieben, gestützt auf die Zahlen dieser Seite");
        return Answer.of("");
    }

    private ZoneId zone() {
        return page().desk().clock().getZone();
    }

    private static void fill(VBox column, String head, List<Assessment.Point> points, String style) {
        List<Node> lines = new ArrayList<>();
        lines.add(Bits.text(head, "column-head"));
        for (Assessment.Point point : points) {
            VBox text = new VBox(1, Bits.wrapped(point.text()));
            if (!point.evidence().isBlank()) text.getChildren().add(Bits.wrapped(point.evidence(), "small"));
            text.getStyleClass().addAll("point", style);
            lines.add(text);
        }
        if (points.isEmpty()) lines.add(Bits.wrapped("Nichts Auffälliges", "small"));
        column.getChildren().setAll(lines);
    }

    @Override List<MenuItem> ownMenu() {
        List<MenuItem> entries = new ArrayList<>();
        entries.add(entry("Von einem Berater schreiben lassen", this::write));
        if (briefing != null && page().desk().written(briefing.subject().key()).isPresent()) {
            entries.add(entry("Wieder aus den Zahlen berechnen", () -> page().desk().write(briefing.subject().key(), null)));
        }
        return entries;
    }

    private void write() {
        if (briefing == null || writing != null) return;
        StockBriefing about = briefing;
        Subject subject = about.subject();
        writing = subject.key();
        failure = "";
        show(about);
        BriefingDesk desk = page().desk();
        desk.context().worker().execute(() -> {
            Assessment written = null;
            String problem = "";
            try {
                String portrait = CompanyPortrait.of(desk.directory().of(subject.company() == null ? "" : subject.company().isin()).orElse(null), about.profile().orElse(null));
                String said = model.apply(BRIEF, Assessment.REQUEST + "\n" + BriefingDigest.text(about, portrait));
                String who = Staff.desk().advisor(Advisor.TRADE).map(Advisor::title).orElse("Berater");
                written = Assessment.parse(said, who, desk.clock().instant());
                if (written.isEmpty()) problem = "Der Berater hat nichts Brauchbares geschrieben. Bitte noch einmal versuchen.";
            } catch (RuntimeException unavailable) {
                problem = unavailable.getMessage() == null || unavailable.getMessage().isBlank() ? "Der Berater hat nicht geantwortet." : unavailable.getMessage();
            }
            Assessment result = written;
            String said = problem;
            Platform.runLater(() -> {
                writing = null;
                if (said.isEmpty()) desk.write(subject.key(), result);
                else if (briefing != null && briefing.subject().key().equals(subject.key())) failure = said;
                if (!closed && briefing != null) show(briefing);
            });
        });
    }

    private void rewritten(String key) {
        if (!closed && briefing != null && briefing.subject().key().equals(key)) show(briefing);
    }

    @Override void close() {
        super.close();
        closed = true;
        page().desk().writtenForProperty().removeListener(rewritten);
    }

    @Override String text() {
        if (shown == null) return super.text();
        return "Dafür: " + words(shown.strengths()) + ". Dagegen: " + words(shown.weaknesses()) + ".";
    }

    private static String words(List<Assessment.Point> points) {
        return points.isEmpty() ? "nichts Auffälliges" : String.join(", ", points.stream().map(Assessment.Point::text).toList());
    }
}
