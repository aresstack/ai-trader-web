package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.briefing.ReportDays;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.events.PastFigures;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.SecurityNews;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.reaction.NewsReactions;
import com.aresstack.aitrader.application.news.reaction.ReactionText;
import com.aresstack.aitrader.application.news.story.DeskSecurityNews;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsViews;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.application.news.story.StoryTexts;
import com.aresstack.aitrader.application.news.tools.NewsTools;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.application.tools.data.NamedSecurities;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.ResearchViews;
import javafx.scene.Node;

import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * Entry point of the feature "S9 und S12: internationale Nachrichten und Insidergeschäfte". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()} and registers its
 * panels and briefing sections through {@code setup.views()}. Only the body changes, never the
 * signature. A failure in here is reported and leaves every other feature running.
 */
public final class NewsFeature {
    /** How long an advisor waits to hear what a warrant follows. */
    private static final Duration PATIENCE = Duration.ofSeconds(8);

    private NewsFeature() {
    }

    public static void install(ResearchSetup setup) {
        MarketIntel intel = MarketIntel.get();
        // The export access is the one the screener settings hold; symbols assigned through a screener hit count as confirmed.
        var access = new demo.ui.fx.research.screener.FinvizAccessSettings(setup.folder("screener").resolve("finviz-access.json"));
        intel.setFinvizAccess(access::get);
        intel.setFinvizEntry(access::entry);
        intel.setScreenerSymbols(instrument -> setup.services()
                .find(com.aresstack.aitrader.application.research.screener.Screeners.class)
                .flatMap(screeners -> screeners.symbolOf(instrument.id(), instrument.isin()))
                .map(symbol -> new com.aresstack.aitrader.application.news.SymbolMatch(symbol, true, "über einen Screener-Treffer zugeordnet"))
                .orElseGet(() -> com.aresstack.aitrader.application.news.SymbolMatch.none("")));
        if (demo.ui.fx.DemoMode.active()) {
            // The demo asks no outside source: invented insider reports and invented international headlines.
            intel.install(new com.aresstack.aitrader.adapter.demo.app.DemoWorldNews(setup.environment().clock()), new com.aresstack.aitrader.adapter.demo.app.DemoInsiderTrades(setup.environment().clock()),
                    com.aresstack.aitrader.adapter.demo.app.DemoInsiderTrades.symbols(), setup.environment().clock());
        } else {
            intel.install(setup.folder("news"));
            // What companies published themselves, for the calendar and the page about a share.
            setup.services().provide(ReportDays.class, intel.reportDays());
            setup.services().provide(PastFigures.class, intel.pastFigures());
        }
        // Other features find the merged news, the insider reports and the symbol lookup by their type.
        setup.services().provide(CombinedNews.class, intel.news());
        setup.services().provide(InsiderTrades.class, intel.insider());
        // What the advisors look up about US companies without a window; registered as desk tools by the application.
        if (intel.context() != null) setup.services().provide(com.aresstack.aitrader.application.context.MarketContext.class, intel.context());
        if (intel.subscriptions() != null) {
            setup.services().provide(NewsSubscriptions.class, intel.subscriptions());
            FollowActions following = new FollowActions(intel.subscriptions(), setup.services());
            setup.services().provide(FollowActions.class, following);
            // "Thema verfolgen" is there wherever the program shows a security.
            setup.services().find(InstrumentActions.class).ifPresent(menus -> following.install(menus, instrument -> focus(setup, instrument).label()));
        }
        // German versions of foreign headlines, for every window that shows news.
        setup.services().provide(NewsInGerman.class, new NewsInGerman(() -> setup.services().find(BackgroundModel.class).orElse(null),
                demo.ui.fx.DemoMode.active() ? new DemoTranslations(setup.environment().clock().instant()) : new GermanNewsFiles(setup.folder("news")),
                setup.environment().clock().withZone(java.time.ZoneId.systemDefault())));
        // All news in one place, for the window and for whoever else wants to know what matters.
        NewsDesk desk = NewsDeskSetup.start(setup);
        setup.services().provide(NewsDesk.class, desk);
        // The same for every part of the program that wants to know what is written about a security.
        setup.services().provide(SecurityNews.class, new DeskSecurityNews(desk, () -> links(setup), instrument -> focus(setup, instrument)));
        StoryTexts texts = PublisherPages.texts(setup.context());
        setup.services().provide(StoryTexts.class, texts);
        // What the windows show of it, so an advisor who is asked about "the news" reads the same ones.
        NewsViews views = new NewsViews();
        setup.services().provide(NewsViews.class, views);
        new NewsTools(desk, views, texts, words -> subject(setup, words), (story, isin) -> setup.services().findOr(NewsReactions.class, NewsReactions.none())
                .answer(NewsReactions.Question.of(story, isin)).flatMap(ReactionText::first), demo.ui.fx.DemoMode.active() ? "Demo: Diese Meldungen sind erfunden." : "").register(setup.tools());
        setup.services().provide(NewsWindowMemory.class, new NewsWindowMemory(setup.folder("news").resolve("window.json")));
        setup.services().provide(SymbolLookup.class, instrument -> intel.insider().symbolOf(instrument));
        setup.views().section("news", "Nachrichten", 100, (context, workspace) -> {
            StoriesView view = new StoriesView(context, desk);
            view.setPrefHeight(320);
            return new ResearchViews.Section() {
                @Override public Node node() { return view; }
                @Override public void show(Selection selection) {
                    view.show(selection == null ? null : selection.instrument());
                }
                @Override public void close() { view.close(); }
            };
        });
    }

    /** The security an advisor names; its news are those of the share or index behind it. */
    private static NewsTools.Subject subject(ResearchSetup setup, String words) {
        NamedSecurities.Found found = new NamedSecurities(setup.context().overview(), setup.services().findOr(SecurityLookup.class, new SecurityLookup(List.of(), null))).find(words);
        if (!found.known()) throw new IllegalArgumentException(found.problem());
        links(setup).await(found.instrument(), PATIENCE);
        return new NewsTools.Subject(links(setup).subject(found.instrument()), focus(setup, found.instrument()));
    }

    /** What the news of a security are, whoever asks for them. */
    private static Focus focus(ResearchSetup setup, Instrument instrument) {
        return NewsFocus.of(instrument, links(setup), setup.context().overview(), Set.of());
    }

    private static ProductLinks links(ResearchSetup setup) {
        return setup.services().findOr(ProductLinks.class, ProductLinks.none());
    }
}
