package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.IndexPulse;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.workspace.PanelKind;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/** What an index consists of: how many of its members rise and fall, and how its industries do. */
final class MembersCard extends Card {
    private static final int INDUSTRIES = 7;
    private final ShareBar breadth = new ShareBar();
    private final Label rising = Bits.whole("", "small"), falling = Bits.whole("", "small");
    private final VBox shares = new VBox(4, breadth, Bits.line(4, rising, Bits.space(), falling));
    private final MoveBars industries = new MoveBars();
    private IndexPulse shown;

    MembersCard(PageActions page) {
        super(BriefingCard.MEMBERS, page);
        breadth.setMaxWidth(Double.MAX_VALUE);
        content(shares, industries);
        details(PanelKind.INDICES, "Alle Werte des Index");
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[]{BriefingFacts.MEMBERS};
    }

    @Override double usualHeight() {
        return 260;
    }

    @Override Answer fill(StockBriefing briefing) {
        IndexPulse pulse = briefing.pulse().orElse(null);
        if (pulse == null || pulse.members() == 0) return Answer.none("Die Zusammensetzung ist noch nicht bekannt", briefing.facts().fact(BriefingFacts.MEMBERS).problem());
        if (!pulse.equals(shown)) {
            shown = pulse;
            long up = pulse.rising(), down = pulse.falling(), still = pulse.moves().size() - up - down;
            breadth.show(List.of(new ShareBar.Piece(up, "up", up + " steigen"), new ShareBar.Piece(still, "still", still + " bewegen sich nicht"), new ShareBar.Piece(down, "down", down + " fallen")));
            rising.setText(up + " steigen");
            falling.setText(down + " fallen");
            List<MoveBars.Row> rows = new ArrayList<>();
            for (IndexPulse.Section section : pulse.sections()) {
                if (section.percent() == null || rows.size() >= INDUSTRIES) continue;
                rows.add(new MoveBars.Row(section.industry(), section.percent(), false, section.industry() + ": " + (section.members() == 1 ? "ein Wert" : section.members() + " Werte") + ", Durchschnitt"));
            }
            industries.show(rows);
            show(industries, !rows.isEmpty());
        }
        show(shares, pulse.telling());
        return Answer.of(pulse.members() + " Werte" + (pulse.breadth().isEmpty() ? "" : ", " + pulse.breadth()));
    }
}
