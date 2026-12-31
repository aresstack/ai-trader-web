package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.briefing.WorldAround;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.world.WorldOfShare;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/** What goes on in the world and reaches the company; a click leads to the event on the globe. */
final class WorldCard extends Card {
    private static final int MOST = 4;

    private final VBox list = new VBox(5);
    private WorldAround shown;
    private Instrument company;

    WorldCard(PageActions page) {
        super(BriefingCard.WORLD, page);
        content(list);
        details(() -> open(null), "Alles dazu auf der Weltkugel");
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[]{BriefingFacts.WORLD};
    }

    @Override double usualHeight() {
        return 215;
    }

    @Override Answer fill(StockBriefing briefing) {
        company = briefing.subject().company();
        WorldAround world = briefing.facts().value(BriefingFacts.WORLD).orElse(null);
        if (world == null) return Answer.none("Keine Weltlage zu diesem Wert", briefing.facts().fact(BriefingFacts.WORLD).problem());
        if (!world.equals(shown)) {
            shown = world;
            List<Node> lines = new ArrayList<>();
            for (WorldAround.Event event : world.events().subList(0, Math.min(MOST, world.events().size()))) lines.add(line(event));
            int more = world.events().size() - MOST;
            if (more > 0) lines.add(Bits.click(Bits.text(more == 1 ? "und 1 weiterer Vorgang" : "und " + more + " weitere Vorgänge", "small"), () -> open(null)));
            for (WorldAround.Line business : world.business()) lines.add(business(business));
            list.getChildren().setAll(lines);
        }
        return Answer.of(world.verdict(), world.events().isEmpty() ? "" : world.basis());
    }

    private Node line(WorldAround.Event event) {
        Label title = Bits.wrapped(event.title(), "headline");
        String about = event.effect() + ", " + event.certainty() + (event.heading().isEmpty() ? "" : " · " + event.heading());
        VBox line = new VBox(1, title, Bits.text(about, "small"));
        return Bits.tip(Bits.click(line, () -> open(event.id())), event.title() + (event.heading().isEmpty() ? "" : ": " + event.heading()) + ".\n" + event.reason()
                + (event.next().isEmpty() ? "" : "\nAls Nächstes: " + event.next() + "."));
    }

    private Node business(WorldAround.Line business) {
        return Bits.tip(Bits.line(6, Bits.symbol(Icons.GLOBE), Bits.wide(Bits.wrapped(business.text(), "second"))), business.reason());
    }

    private void open(String event) {
        if (company != null) page().desk().context().research().find(WorldOfShare.class).ifPresent(world -> world.show(company, event));
    }

    @Override String text() {
        if (shown == null) return super.text();
        List<String> lines = new ArrayList<>(List.of(super.text()));
        shown.events().stream().limit(MOST).forEach(event -> lines.add(event.title() + ": " + event.effect() + ", " + event.certainty()));
        shown.business().forEach(business -> lines.add(business.text()));
        return String.join("\n", lines);
    }
}
