package demo.ui.fx.research.journal;

import com.aresstack.aitrader.domain.journal.JournalFigures;
import com.aresstack.aitrader.domain.journal.JournalText;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** The key figures of the finished trades in one line. */
final class FigureRow extends FlowPane {
    private final Figure total = new Figure("journal-total", "Ergebnis"), hits = new Figure("journal-hits", "Trefferquote"),
            sizes = new Figure("journal-sizes", "Gewinn / Verlust im Mittel"), risk = new Figure("journal-risk", "Je Euro Risiko"),
            days = new Figure("journal-days", "Gewinner / Verlierer gehalten"), stops = new Figure("journal-stops", "Stopp eingehalten");

    private static final class Figure extends VBox {
        private final Label value = new Label("–"), caption = new Label();

        private Figure(String id, String meaning) {
            value.setId(id);
            value.getStyleClass().add("figure");
            caption.setText(meaning);
            caption.getStyleClass().add("caption");
            for (Label label : new Label[]{value, caption}) label.setMinWidth(Region.USE_PREF_SIZE);
            getChildren().addAll(value, caption);
        }

        private void show(String text, String about) {
            value.setText(text);
            JournalUi.tip(value, about);
            JournalUi.tip(caption, about);
        }
    }

    FigureRow() {
        super(24, 6);
        setId("journal-figures");
        getStyleClass().add("figures");
        setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(total, hits, sizes, risk, days, stops);
    }

    void show(JournalFigures figures, double open) {
        boolean any = figures.count() > 0;
        total.show(any ? JournalText.signed(figures.total()) : "–", !any ? "" : "Summe aus " + JournalText.ofTrades(figures.count()) + " nach "
                + JournalText.euros(figures.fees()) + " Gebühren. Im Schnitt " + JournalText.signed(figures.mean()) + " je Geschäft."
                + (open == 0 ? "" : " Dazu kommen " + JournalText.signed(open) + " aus Teilverkäufen laufender Geschäfte, sie sind hier nicht enthalten."));
        JournalUi.colour(total.value, any ? figures.total() : null);
        double needed = figures.neededHitRate();
        hits.show(any ? Math.round(figures.hitRate()) + " %" : "–", !any ? "" : figures.gains() + " von " + JournalText.ofTrades(figures.count()) + " endeten mit Gewinn."
                + (Double.isNaN(needed) ? "" : " Bei der Größe deiner Gewinne und Verluste brauchst du " + Math.round(needed) + " %, um auf null zu kommen."));
        sizes.show(!any ? "–" : (figures.gains() == 0 ? "–" : JournalText.euros(figures.meanGain())) + " / " + (figures.losses() == 0 ? "–" : JournalText.euros(figures.meanLoss())),
                "Was ein Gewinn im Schnitt brachte und was ein Verlust im Schnitt kostete.");
        risk.show(figures.perRisk() == null ? "–" : JournalText.signed(figures.perRisk()), "So viel brachte dir im Schnitt jeder Euro, den du bis zum Stopp riskiert hast. Gerechnet aus "
                + JournalText.ofTrades(figures.risked()) + " mit Stopp.");
        JournalUi.colour(risk.value, figures.perRisk());
        // Without any stop there is nothing to say; the habits tell that stops are missing.
        JournalUi.show(risk, figures.perRisk() != null);
        JournalUi.show(stops, figures.stops() > 0);
        days.show(!any ? "–" : span(figures.gainDays()) + " / " + span(figures.lossDays()), "Wie lange du Gewinner und Verlierer üblicherweise hältst (mittlerer Wert). "
                + "Verlierer sollten nicht länger bleiben als Gewinner.");
        stops.show(figures.stops() == 0 ? "–" : figures.stops() - figures.broken() + " von " + figures.stops(), figures.count() - figures.stops() + " weitere Geschäfte hatten gar keinen Stopp.");
    }

    private static String span(double days) {
        return Double.isNaN(days) ? "–" : JournalText.span(days);
    }
}
