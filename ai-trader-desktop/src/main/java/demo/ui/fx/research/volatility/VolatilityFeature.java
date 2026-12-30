package demo.ui.fx.research.volatility;

import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.statistics.SecurityStatistics;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.volatility.Volatilities;
import com.aresstack.aitrader.application.volatility.VolatilityPicture;
import com.aresstack.aitrader.application.volatility.VolatilityText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.BrokerInstruments;
import demo.ui.fx.research.ResearchSetup;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** The small window that shows how much a security fluctuates and how much the market expects it to, and the same for the advisors. */
public final class VolatilityFeature {
    private static final Duration PATIENCE = Duration.ofSeconds(40);
    private static final DailyHistory NO_DAYS = (isin, name, market, sessions) -> Optional.empty();

    private VolatilityFeature() {
    }

    public static void install(ResearchSetup setup) {
        ResearchServices services = setup.services();
        Volatilities volatilities = new Volatilities(new Volatilities.Sources(
                () -> services.findOr(SecurityStatistics.class, SecurityStatistics.none()),
                () -> services.findOr(DailyHistory.class, NO_DAYS),
                () -> services.findOr(FittingProducts.class, FittingProducts.none()),
                () -> services.findOr(ProductLinks.class, ProductLinks.none()),
                () -> services.find(ProductSituations.class),
                new DiaryFile(setup.folder("volatility").resolve("expected.json"), setup.environment().worker())),
                setup.environment().clock(), setup.environment().worker());
        services.provide(Volatilities.class, volatilities);
        setup.views().panel(PanelKind.VOLATILITY, (state, context, workspace) -> new VolatilityPanel(volatilities, context.connection()));
        setup.tools().register(new DeskTool("statistics_volatility",
                "How much fluctuation the market expects for a share or index right now (from its volatility index or from the prices of comparable warrants), "
                        + "next to what the price really did, whether warrants are dear or cheap at the moment, and the usual move of a day. "
                        + "Given the ISIN of a warrant it also compares that one with similar warrants. Takes up to half a minute.",
                List.of(new DeskTool.Parameter("isin", "ISIN of the share, index or warrant.", DeskTool.Kind.TEXT, true)),
                arguments -> {
                    String isin = String.valueOf(arguments.get("isin")).strip();
                    Instrument instrument = BrokerInstruments.byIsin(setup.context().overview(), isin)
                            .orElseThrow(() -> new IllegalArgumentException("Zu " + isin + " wurde kein Wertpapier gefunden."));
                    VolatilityPicture picture = volatilities.await(instrument, PATIENCE);
                    return DeskToolResult.text(picture == null || picture.empty() ? "Zu " + isin + " ist die Schwankung nicht bekannt." : VolatilityText.all(picture));
                }));
    }
}
