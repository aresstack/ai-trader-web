package demo.ui.fx.panel;

import com.aresstack.aitrader.application.chart.ShortName;
import com.aresstack.aitrader.application.exchanges.QuoteFacts;
import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.application.exchanges.VenueHistory;
import com.aresstack.aitrader.application.exchanges.VenueText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.product.ProductLink;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.ui.ChangeBadge;
import demo.ui.fx.ui.PriceGlow;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.geometry.Pos;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;

/**
 * The share or the index behind a warrant with its own price, because that is what moves the warrant. A click opens its chart.
 * Without a product there is no such line.
 */
final class UnderlyingRow extends HBox {
    private final Hyperlink name = new Hyperlink();
    private final Label price = new Label(), percent = new Label();
    private final PriceGlow light = new PriceGlow(price);
    private final ChangeBadge change = new ChangeBadge(percent);
    private final Tooltip tip = new Tooltip();
    private final FxWorkspace workspace;
    private ProductLink link;

    UnderlyingRow(FxWorkspace workspace) {
        super(8);
        this.workspace = workspace;
        getStyleClass().add("quote-underlying");
        setAlignment(Pos.CENTER_LEFT);
        name.setId("quote-underlying");
        name.getStyleClass().add("link-button");
        name.setTooltip(tip);
        name.setMinWidth(0);
        name.setFocusTraversable(false);
        name.setOnAction(event -> {
            name.setVisited(false);
            Instrument behind = link.underlying().orElseThrow();
            workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, behind, link.listing().orElse(null)));
        });
        AdvisorMay.press(name);
        // Where it gets tight the name becomes shorter, never the price.
        for (Label figure : new Label[] {price, percent}) figure.setMinWidth(USE_PREF_SIZE);
        price.setId("quote-underlying-price");
        percent.setId("quote-underlying-change");
        Region between = new Region();
        setHgrow(between, Priority.ALWAYS);
        getChildren().addAll(name, between, light, change);
        managedProperty().bind(visibleProperty());
        about(null);
    }

    /** @param now null while nothing is known */
    void about(ProductLink now) {
        boolean another = now == null || link == null || !now.subject().id().equals(link.subject().id());
        link = now;
        boolean behind = now != null && now.product() && now.underlying().isPresent();
        setVisible(behind);
        if (behind) {
            name.setText(ShortName.of(now.underlying().get()));
            tip.setText(now.underlying().get().name() + " bewegt diesen Schein. Klick öffnet den Chart dazu.");
        }
        if (another) show(null, null, null);
    }

    /** @param quote of the share or index; null while it has not come yet */
    void show(MarketDataSnapshot quote, Instant now, ZoneId zone) {
        light.setVisible(quote != null);
        change.setVisible(quote != null);
        if (quote == null) return;
        Instrument behind = link.underlying().orElseThrow();
        QuoteFacts facts = QuoteFacts.of(behind, quote, false, VenueHistory.NONE, now, zone);
        price.setText(facts.price().map(value -> behind.isIndex() ? QuoteText.price(value) : VenueText.each(value, quote.listing().currency())).orElse(QuoteText.MISSING));
        light.price(quote.listing().id(), facts.price().orElse(null), facts.at().orElse(null));
        QuoteCard.write(change, percent, facts);
    }

    /** The sign of a change as it is read: nothing below a hundredth of a percent. */
    static int direction(BigDecimal percentage) {
        return percentage.setScale(2, RoundingMode.HALF_UP).signum();
    }
}
