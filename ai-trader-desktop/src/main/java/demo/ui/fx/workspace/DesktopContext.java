package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.ConnectionController;

import java.util.concurrent.Executor;

/** Services shared by panels and explorers; created once by the composition root. */
public record DesktopContext(FxWorkspace workspace, MarketOverview overview, LiveNews news,
                             ReadNewsArticle articles, Watchlists watchlists,
                             AccountOverviewController accountOverview, ConnectionController connection,
                             ListingPreference listingPreference, Executor worker) {
}
