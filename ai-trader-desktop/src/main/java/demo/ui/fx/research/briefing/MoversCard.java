package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.IndexPulse;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.workspace.PanelKind;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/** The members of an index that rose and fell the most; a click shows one of them in this window. */
final class MoversCard extends Card {
    private static final int EACH = 5;
    private final VBox rising = new VBox(3), falling = new VBox(3);
    private IndexPulse shown;

    MoversCard(PageActions page) {
        super(BriefingCard.MOVERS, page);
        HBox columns = new HBox(16, rising, falling);
        for (VBox column : List.of(rising, falling)) {
            HBox.setHgrow(column, Priority.ALWAYS);
            column.setPrefWidth(120);
            column.setMinWidth(0);
        }
        content(columns);
        details(PanelKind.MARKET_MAP, "Alle Werte auf der Marktkarte");
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[]{BriefingFacts.MEMBERS};
    }

    @Override double usualHeight() {
        return 190;
    }

    @Override Answer fill(StockBriefing briefing) {
        IndexPulse pulse = briefing.pulse().orElse(null);
        if (pulse == null || pulse.moves().isEmpty()) return Answer.none("Noch keine Kurse der Mitglieder bekannt", briefing.facts().fact(BriefingFacts.MEMBERS).problem());
        if (!pulse.equals(shown)) {
            shown = pulse;
            fill(rising, "Gewinner", pulse.winners(EACH));
            fill(falling, "Verlierer", pulse.losers(EACH));
        }
        return Answer.of(pulse.text(), pulse.session() == null ? "" : "Handelstag " + BriefingText.day(pulse.session(), briefing.today()));
    }

    private void fill(VBox column, String head, List<IndexPulse.MemberMove> moves) {
        List<Node> lines = new ArrayList<>();
        lines.add(Bits.text(head, "column-head"));
        for (IndexPulse.MemberMove move : moves) {
            HBox line = Bits.line(6, Bits.wide(Bits.text(move.name())), Bits.move(move.percent()));
            Bits.click(line, () -> page().go(move.isin(), move.name()));
            lines.add(Bits.tip(line, move.name() + (move.price() == null ? "" : ": " + BriefingText.price(move.price(), move.currency()))));
        }
        if (moves.isEmpty()) lines.add(Bits.text("keine", "small"));
        column.getChildren().setAll(lines);
    }
}
