package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;
import demo.ui.fx.research.ResearchViews;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Optional;

/**
 * The section "Branchenumfeld" of the stock briefing: the selected instrument next to its
 * industry, its sector and the index. The instrument is found on the board by its ISIN, else by
 * its ticker or exact name when exactly one stock matches; an ambiguous match is never forced.
 */
final class SectorBriefingSection implements ResearchViews.Section {
    private final MarketModel model;
    private final StockDetailPane detail;
    private final Label hint = new Label();
    private final VBox box = new VBox();
    private final Subscription modelEvents;
    private final Subscription focusEvents;
    private Selection selection;

    SectorBriefingSection(MarketModel model) {
        this.model = model;
        this.detail = new StockDetailPane(null, null, model, null, null);
        detail.setPrefHeight(230);
        hint.getStyleClass().add("placeholder");
        hint.setId("briefing-sectors-hint");
        hint.setWrapText(true);
        hint.setPadding(new Insets(8));
        box.setId("briefing-sectors-box");
        modelEvents = model.observe(this::render);
        focusEvents = model.focus().observe(state -> render());
        render();
    }

    @Override public Node node() {
        return box;
    }

    @Override public void show(Selection next) {
        selection = next;
        model.ensureLoaded();
        render();
    }

    private void render() {
        Optional<SectorBoard> board = model.data().board();
        String text;
        if (selection == null) {
            text = "Instrument auswählen, um sein Branchenumfeld zu sehen.";
        } else if (board.isEmpty()) {
            text = model.loading() ? "Branchendaten werden geladen …" : "Keine Branchendaten: " + model.data().view().warning();
        } else {
            Optional<SectorStock> stock = find(board.get(), selection.instrument());
            if (stock.isPresent() && detail.show(stock.get().symbol())) {
                box.getChildren().setAll(detail);
                return;
            }
            text = selection.instrument().name() + " ist in " + board.get().universeLabel()
                    + " nicht eindeutig zu finden; das Branchenumfeld bleibt offen.";
        }
        hint.setText(text);
        box.getChildren().setAll(hint);
    }

    static Optional<SectorStock> find(SectorBoard board, Instrument instrument) {
        String isin = instrument.isin();
        if (isin != null && !isin.isBlank()) {
            Optional<SectorStock> byIsin = board.stocks().stream().filter(stock -> isin.equalsIgnoreCase(stock.isin())).findFirst();
            if (byIsin.isPresent()) return byIsin;
        }
        String symbol = instrument.symbol();
        String name = instrument.name();
        List<SectorStock> matches = board.stocks().stream().filter(stock -> symbol != null && !symbol.isBlank()
                && stock.symbol().equalsIgnoreCase(symbol) || name != null && stock.name().equalsIgnoreCase(name)).toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    @Override public void close() {
        modelEvents.close();
        focusEvents.close();
        detail.close();
    }
}
