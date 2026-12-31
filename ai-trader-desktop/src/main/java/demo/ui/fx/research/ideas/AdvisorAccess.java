package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.ideas.IdeaTools;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.tools.data.NamedSecurities;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.product.ProductLink;
import demo.ui.fx.present.Stagehand;

import java.time.Duration;
import java.util.List;

/** What the advisors' tools need of the running application: securities by name, and the window. */
final class AdvisorAccess implements IdeaTools.Desk {
    private static final Duration PATIENCE = Duration.ofSeconds(20);

    private final MarketOverview overview;
    private final ResearchServices services;
    private final MarketShares shares;
    private final IdeasDesk desk;

    AdvisorAccess(MarketOverview overview, ResearchServices services, MarketShares shares, IdeasDesk desk) {
        this.overview = overview;
        this.services = services;
        this.shares = shares;
        this.desk = desk;
    }

    @Override public IdeaSecurity share(String words) {
        NamedSecurities.Found found = new NamedSecurities(overview, services.findOr(SecurityLookup.class, new SecurityLookup(List.of(), null))).find(words);
        if (!found.known()) throw new IllegalArgumentException("„" + words + "“: " + found.problem());
        ProductLink link = services.findOr(ProductLinks.class, ProductLinks.none()).await(found.instrument(), PATIENCE);
        if (link.product() && !link.known()) {
            throw new IllegalArgumentException("„" + found.instrument().name() + "“ ist ein Schein oder Zertifikat, und worauf es sich bezieht, ist nicht bekannt. "
                    + "Welche Aktie steht dahinter?");
        }
        Instrument share = link.subject();
        if (share.isIndex()) throw new IllegalArgumentException("„" + share.name() + "“ ist ein Index. Ideen gibt es nur zu Aktien und zu den Scheinen darauf.");
        return shares.of(share);
    }

    @Override public String viewed() {
        return desk.front().name();
    }

    @Override public void show(String wanted) {
        IdeasDesk.ui(() -> desk.show(null, wanted));
        Stagehand.get().open(PanelKind.IDEAS, null);
    }

    @Override public String pending() {
        return desk.pending();
    }

    @Override public boolean isPaper(PositionAdvice advice, String number) {
        return desk.paper(advice.position()).map(HeldPositions.Paper::instrument)
                .filter(paper -> number.equalsIgnoreCase(paper.wkn()) || number.equalsIgnoreCase(paper.isin()) || number.equalsIgnoreCase(paper.symbol())).isPresent();
    }

    @Override public String atStop(PositionAdvice advice) {
        return desk.atStop(advice);
    }
}
