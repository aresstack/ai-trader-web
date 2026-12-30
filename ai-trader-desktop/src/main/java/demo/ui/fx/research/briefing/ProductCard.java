package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import demo.ui.fx.research.product.ProductView;

/** How a warrant or certificate stands: in one sentence, in figures, and what becomes of it when the underlying moves. */
final class ProductCard extends Card {
    private final ProductView view;
    private StockBriefing briefing;

    ProductCard(PageActions page) {
        super(BriefingCard.PRODUCT, page);
        view = ProductView.of(page.desk().context().research(), ProductView.Size.FULL);
        content(view);
        details(PanelKind.PRODUCT_COMPARISON, "Mit anderen Scheinen vergleichen");
        // It appears by itself as soon as it knows what the product is.
        view.visibleProperty().addListener((property, before, now) -> {
            if (briefing != null) show(briefing);
        });
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[]{BriefingFacts.PRODUCT};
    }

    @Override double usualHeight() {
        return 330;
    }

    /** The table with its value on other days and at other prices is not cut. */
    @Override double leastWidth() {
        return 410;
    }

    @Override Answer fill(StockBriefing next) {
        briefing = next;
        view.show(next.subject().instrument());
        return view.isVisible() ? Answer.of("") : Answer.none("Zu diesem Produkt sind keine Angaben bekannt", next.facts().fact(BriefingFacts.PRODUCT).problem());
    }

    @Override String text() {
        ProductSituation situation = view.situation();
        return situation == null ? super.text() : ProductText.describe(situation.link()) + ". " + ProductText.sentence(situation);
    }

    @Override void close() {
        super.close();
        view.close();
    }
}
