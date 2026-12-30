package demo.ui.fx.research.trader;

import com.aresstack.aitrader.adapter.local.trader.JsonTraderProfileStore;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trader.TraderTools;
import com.aresstack.aitrader.application.trading.cost.FeeTools;
import demo.ui.fx.research.ResearchSetup;

/**
 * "Mein Handel": the one place that knows what the user trades and how much one trade may cost. A service
 * without a window; the card to change it is {@link TraderProfilePane}.
 */
public final class TraderFeature {
    private TraderFeature() {
    }

    public static void install(ResearchSetup setup) {
        TraderProfiles profiles = new TraderProfiles(
                new JsonTraderProfileStore(setup.folder("trader").resolve("profile.json")), setup.environment().worker());
        setup.services().provide(TraderProfiles.class, profiles);
        TraderTools.register(setup.tools(), profiles);
        FeeTools.register(setup.tools(), () -> setup.context().trading().costs(), () -> profiles.current().stakePerTrade(), setup.environment().clock());
    }
}
