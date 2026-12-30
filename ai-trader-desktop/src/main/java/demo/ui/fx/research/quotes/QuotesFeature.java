package demo.ui.fx.research.quotes;

import com.aresstack.aitrader.adapter.local.quotes.JsonQuoteChoices;
import com.aresstack.aitrader.adapter.local.quotes.JsonSpreadMemory;
import com.aresstack.aitrader.application.exchanges.QuoteChoices;
import com.aresstack.aitrader.application.exchanges.SpreadMemory;
import com.aresstack.aitrader.application.exchanges.VenueHistories;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.ResearchViews;
import javafx.scene.Node;

import java.nio.file.Path;

/**
 * Entry point of the feature "P8: Kursquellen zusammenführen und bewerten". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()} and registers its
 * panels and briefing sections through {@code setup.views()}. Only the body changes, never the
 * signature. A failure in here is reported and leaves every other feature running.
 */
public final class QuotesFeature {
    private QuotesFeature() {
    }

    public static void install(ResearchSetup setup) {
        Path folder = setup.folder("quotes");
        setup.services().provide(QuoteChoices.class, new QuoteChoices(new JsonQuoteChoices(folder.resolve("choices.json")), setup.environment().worker()));
        setup.services().provide(SpreadMemory.class, new SpreadMemory(new JsonSpreadMemory(folder.resolve("spreads.json")), setup.environment().worker()));
        setup.services().provide(VenueHistories.class, new VenueHistories((venue, request) -> setup.context().overview().history(venue, request).candles(), setup.environment().clock()));
        setup.views().panel(PanelKind.QUOTE_SOURCES, PriceSourcesPanel::create);
        setup.views().section("quotes", PriceSourcesPanel.TITLE, 500, (context, workspace) -> {
            PriceSourcesPanel panel = PriceSourcesPanel.create(null, context, workspace);
            return new ResearchViews.Section() {
                @Override public Node node() { return panel.node(); }
                @Override public void show(Selection selection) { panel.selectionChanged(selection); }
                @Override public void close() { panel.close(); }
            };
        });
    }
}
