package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsViews;
import com.aresstack.aitrader.application.news.story.StoryFilter.Scope;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.workspace.PanelSettings.NewsSettings;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.MarketScope.Part;
import com.aresstack.aitrader.domain.MarketScope.Place;
import com.aresstack.aitrader.domain.NewsPeriod;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import demo.ui.fx.present.Grid;
import demo.ui.fx.present.PanelReader;
import demo.ui.fx.present.Setting;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.SearchField;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static demo.ui.fx.research.news.NewsBench.assertContains;
import static demo.ui.fx.research.news.NewsBench.await;
import static demo.ui.fx.research.news.NewsBench.list;
import static demo.ui.fx.research.news.NewsBench.onFx;
import static demo.ui.fx.research.news.NewsBench.rows;
import static demo.ui.fx.research.news.NewsBench.seen;
import static demo.ui.fx.research.news.NewsBench.status;
import static demo.ui.fx.research.news.NewsBench.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The news window as a user works with it. All companies, publishers and headlines are invented. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class StoriesViewTest {
    private static final String OUTLOOK = "Mustermotoren hebt Prognose an", STUDY = "Sample Pharma veröffentlicht Studie zu neuem Wirkstoff",
            MARKET = "Aktien Frankfurt Schluss: Dax kaum verändert", PLANT = "Mustermotoren eröffnet neues Werk";

    private NewsBench bench;

    @BeforeEach void news() throws Exception {
        // The user looked last yesterday evening.
        bench = new NewsBench(Instant.parse("2026-12-29T21:00:00Z"));
        bench.headline("n1", OUTLOOK, Duration.ofMinutes(30), NewsBench.MOTOREN);
        bench.outside("Mustermotoren hebt die Prognose an", "Beispielblatt", Duration.ofMinutes(25));
        bench.headline("n2", STUDY, Duration.ofHours(20), NewsBench.PHARMA);
        bench.headline("n3", MARKET, Duration.ofHours(15));
        bench.headline("n4", PLANT, Duration.ofDays(6), NewsBench.MOTOREN);
    }

    @AfterEach void close() throws Exception {
        bench.close();
    }

    @Test void anEventIsOneRowAndItsArticleStandsBesideTheList() throws Exception {
        bench.connected = true;
        StoriesView view = bench.open(1300, 700);
        onFx(() -> {
            bench.connection.connect();
            view.set(new NewsSettings(Scope.ALL));
            return null;
        });
        await("all four events", () -> rows(view).size() > 4);
        bench.settle();
        assertEquals(List.of("[Heute]", OUTLOOK, "[Gestern]", MARKET, STUDY, "[Donnerstag, 24. Dezember]", PLANT), rows(view));
        assertContains(text(list(view)), "2 Quellen");
        assertContains(text(list(view)), "08:30");

        // The newest story is open without a click, but the user has not chosen it, so it stays new.
        assertContains(text(seen(view, "#news-reader")), OUTLOOK);
        assertTrue(onFx(() -> bench.desk.look().isNew(bench.desk.board().story("n1").orElseThrow())));

        bench.key(view, KeyCode.DOWN);
        await("the article of the broker", () -> text(view.lookup("#news-reader")).contains("Text zu n3"));
        assertContains(text(seen(view, "#news-reader")), MARKET);
        bench.key(view, KeyCode.DOWN);
        assertContains(text(seen(view, "#news-reader")), STUDY);
        bench.key(view, KeyCode.UP);
        bench.key(view, KeyCode.UP);
        assertFalse(onFx(() -> bench.desk.look().isNew(bench.desk.board().story("n1").orElseThrow())), "chosen by the user");
        assertContains(text(seen(view, "#news-reader")), "Beispielblatt");

        // Closed, the list has the whole width, also after the window was made again; a click opens it again.
        onFx(() -> {
            ((ButtonBase) view.lookup("#news-close")).fire();
            return null;
        });
        bench.settle();
        assertNull(seen(view, "#news-reader"));
        assertTrue(onFx(() -> list(view).getWidth()) > 1200);
        bench.click(view, STUDY);
        assertContains(text(seen(view, "#news-reader")), STUDY);
    }

    @Test void aNarrowWindowShowsTheArticleInPlaceOfTheList() throws Exception {
        StoriesView view = bench.open(360, 420);
        assertNotNull(seen(view, "#news-list"));
        assertNull(seen(view, "#news-reader"));
        bench.click(view, OUTLOOK);
        assertNull(seen(view, "#news-list"));
        assertContains(text(seen(view, "#news-reader")), OUTLOOK);
        onFx(() -> {
            ((ButtonBase) view.lookup("#news-next")).fire();
            return null;
        });
        bench.settle();
        assertFalse(text(seen(view, "#news-reader")).contains(OUTLOOK), "the next story is open");
        bench.key(view, KeyCode.ESCAPE);
        assertNotNull(seen(view, "#news-list"));
        assertNull(seen(view, "#news-reader"));
    }

    @Test void whatCameInSinceTheLastLookStandsFirst() throws Exception {
        StoriesView view = bench.open(700, 500);
        onFx(() -> {
            view.set(new NewsSettings(Scope.IMPORTANT));
            return null;
        });
        await("the important news", () -> rows(view).getFirst().startsWith("[Neu seit"));
        assertEquals("[Neu seit gestern, 22:00]", rows(view).getFirst());
        assertEquals(OUTLOOK, rows(view).get(1), "the user holds the share");
    }

    @Test void theNewsOfAShareComeFirstAndOlderOnesFollowAtTheEnd() throws Exception {
        bench.pages.add(List.of(bench.listed("p1", "ROUNDUP: Mustermotoren hebt Prognose an", Duration.ofMinutes(28)),
                bench.listed("p2", "Aktien Europa: Autowerte an der Spitze", Duration.ofHours(30))));
        bench.pages.add(List.of(bench.listed("p3", "Mustermotoren ernennt neue Finanzchefin", Duration.ofDays(33))));
        StoriesView view = bench.open(900, 700);
        onFx(() -> {
            view.show(NewsBench.MOTOREN_SHARE);
            return null;
        });
        await("the older page", () -> rows(view).contains("Mustermotoren ernennt neue Finanzchefin"));
        bench.settle();
        List<String> rows = rows(view);
        assertEquals(List.of("[Direkt zu Mustermotoren]", OUTLOOK, PLANT, "Mustermotoren ernennt neue Finanzchefin", "[Erwähnt Mustermotoren]",
                "Aktien Europa: Autowerte an der Spitze"), rows.subList(0, 6));
        assertFalse(rows.subList(0, 6).contains(STUDY));
        assertTrue(status(view).startsWith("4 Meldungen seit 27.11."), status(view));

        // Its name is in every headline, so the rows do not repeat it.
        assertTrue(onFx(() -> list(view).lookupAll(".story-value").stream().noneMatch(node -> ((Label) node).getText().equals("Mustermotoren"))));

        // Without a security there is nothing to choose "Dieser Wert" for; the window shows what matters, and says so.
        onFx(() -> {
            view.show(null);
            return null;
        });
        await("the important news", () -> onFx(() -> ((MenuButton) view.lookup("#news-scope")).getText()).equals("Wichtiges"));
    }

    /** The share fell after the outlook this morning; the other one rose for a day after the study and lost a part of it again. */
    private void trade() {
        Instant outlook = bench.now.minus(Duration.ofMinutes(30)), study = bench.now.minus(Duration.ofHours(20));
        bench.prices.put(NewsBench.MOTOREN, at -> at.isAfter(outlook) ? 97.0 : 100.0);
        bench.prices.put(NewsBench.PHARMA, at -> !at.isAfter(study) ? 50.0 : at.isBefore(study.plus(Duration.ofMinutes(90))) ? 52.0
                : at.isBefore(study.plus(Duration.ofHours(10))) ? 55.0 : 54.0);
        bench.trade();
    }

    @Test void aRowTellsWhatThePriceMadeOfAReportAndTheArticleTellsMore() throws Exception {
        trade();
        StoriesView view = bench.open(1300, 700);
        onFx(() -> {
            view.set(new NewsSettings(Scope.ALL));
            return null;
        });
        await("the price of the first report", () -> text(list(view)).contains("Mustermotoren\n−3 %"));
        await("the price of the second one", () -> text(list(view)).contains("Sample Pharma\n+10 %"));
        await("a price that did not move", () -> text(list(view)).contains("Mustermotoren\n0 %"));
        assertEquals(List.of("price-down"), colour(view, "−3 %"));
        assertEquals(List.of("price-up"), colour(view, "+10 %"));
        assertEquals(List.of(), colour(view, "0 %"));

        // Half an hour after the outlook there is neither a first hour nor a first day yet.
        String article = text(seen(view, "#news-reader"));
        assertContains(article, OUTLOOK);
        assertContains(article, "Seitdem");
        assertFalse(article.contains("1. Stunde"), article);
        bench.click(view, STUDY);
        article = text(seen(view, "#news-reader"));
        for (String part : List.of("1. Stunde\n", "1. Tag\n", "Seitdem\n", "+4 %\n", "+10 %\n", "+8 %\n")) assertContains(article, part);
        String all = onFx(() -> view.lookup("#news-reader").lookupAll(".reaction-move").stream().map(node -> ((Label) node).getTooltip().getText()).findFirst().orElseThrow());
        assertEquals("Sample Pharma nach der Meldung\n1. Stunde: +4 %\n1. Tag: +10 %\nSeitdem: +8 %\nTradegate, 09:00", all);
    }

    private static List<String> colour(StoriesView view, String move) throws Exception {
        return onFx(() -> list(view).lookupAll(".story-move").stream().filter(node -> ((Label) node).getText().equals(move)).findFirst().orElseThrow()
                .getStyleClass().stream().filter(style -> style.startsWith("price-")).toList());
    }

    @Test void aWarrantIsMeasuredBesideItsShare() throws Exception {
        trade();
        Instant outlook = bench.now.minus(Duration.ofMinutes(30));
        Instrument warrant = new Instrument("DEMO-W1", "Muster Call 110 Juni 2027", "", "EUR", "", "DEMO0W", BigDecimal.ONE, List.of(), "", "Optionsschein");
        bench.prices.put(warrant.id(), at -> at.isAfter(outlook) ? 1.7 : 2.0);
        bench.services.provide(ProductLinks.class, linking(warrant, NewsBench.MOTOREN_SHARE));
        StoriesView view = bench.open(1300, 700);
        onFx(() -> {
            // The window around it hands over the share and tells the warrant beside it.
            view.setChosen(() -> Optional.of(warrant));
            view.show(NewsBench.MOTOREN_SHARE);
            return null;
        });
        await("the news of the share", () -> rows(view).getFirst().equals("[Direkt zu Mustermotoren]"));
        bench.click(view, OUTLOOK);
        await("both prices", () -> text(seen(view, "#news-reader")).contains("−15 %") && text(seen(view, "#news-reader")).contains("−3 %"));
        assertContains(text(seen(view, "#news-reader")), "Dieser Schein\n");
        // In the list it is about the share alone, so the percentage needs no name.
        await("the price in the list", () -> text(list(view)).contains("−3 %"));
        assertFalse(text(list(view)).contains("\nMustermotoren\n"), text(list(view)));
        assertFalse(text(list(view)).contains("−15 %"));

        // A share the warrant has nothing to do with is told alone.
        onFx(() -> {
            view.show(NewsBench.PHARMA_SHARE);
            return null;
        });
        await("the news of the other share", () -> rows(view).getFirst().equals("[Direkt zu Sample Pharma]"));
        bench.click(view, STUDY);
        await("its price", () -> text(seen(view, "#news-reader")).contains("+10 %"));
        assertFalse(text(seen(view, "#news-reader")).contains("Dieser Schein"));
    }

    private static ProductLinks linking(Instrument product, Instrument underlying) {
        ProductLinks none = ProductLinks.none();
        return new ProductLinks() {
            @Override public ProductLink find(Instrument instrument) {
                return instrument.id().equals(product.id()) ? ProductLink.searching(product).to(underlying, Optional.empty()) : none.find(instrument);
            }

            @Override public List<ProductLink> on(Instrument share) {
                return List.of();
            }

            @Override public Subscription onChange(Consumer<ProductLink> listener) {
                return none.onChange(listener);
            }

            @Override public void learn(Instrument one, Instrument other, DerivativeTerms terms) {
            }

            @Override public void choose(Instrument one, Instrument other) {
            }
        };
    }

    @Test void theMarketAnswersWhatConcernsNoCompany() throws Exception {
        String rates = "Fed senkt die Zinsen überraschend";
        bench.headline("n5", rates, Duration.ofHours(17));
        bench.outside(rates, "Beispielblatt", Duration.ofHours(17));
        Instant told = bench.now.minus(Duration.ofHours(17));
        bench.prices.put("US6488151084", at -> at.isAfter(told) ? 6060.0 : 6000.0);
        bench.trade();
        StoriesView view = bench.open(1300, 700);
        onFx(() -> {
            view.set(new NewsSettings(Scope.IMPORTANT));
            return null;
        });
        await("the move of the market", () -> text(list(view)).contains("S&P 500\n+1 %"));
        bench.click(view, rates);
        String article = text(seen(view, "#news-reader"));
        assertContains(article, "S&P 500\n");
        assertContains(article, "1. Stunde\n");
    }

    @Test void twoWindowsKeepTheirOwnFilters() throws Exception {
        StoriesView one = bench.open(900, 500), other = bench.open(900, 500);
        List<NewsSettings> told = new ArrayList<>();
        onFx(() -> {
            one.setOnSettings(told::add);
            one.set(new NewsSettings(Scope.ALL).with(NewsPeriod.TODAY));
            other.set(new NewsSettings(Scope.ALL).withSources(Set.of("Agentur")));
            return null;
        });
        await("both filters", () -> rows(one).size() == 2 && rows(other).size() == 7);
        assertEquals(List.of("[Heute]", OUTLOOK), rows(one));
        assertEquals(List.of(), told, "nobody chose anything");
        onFx(() -> {
            choose((MenuButton) one.lookup("#news-scope"), "Meine Werte");
            return null;
        });
        assertEquals(Scope.MINE, told.getLast().scope());
        assertEquals(NewsPeriod.TODAY, told.getLast().period(), "the rest stays");
        assertEquals(7, rows(other).size());
    }

    /** Of a place and a security, the one the user chose last is on screen. */
    @Test void aPlaceTakesTheRoomOfASecurityUntilTheNextOne() throws Exception {
        MarketScope usa = MarketScope.ALL.withPlace(Place.country("US", "USA"));
        StoriesView view = bench.open(1300, 700);
        List<NewsSettings> told = new ArrayList<>();
        onFx(() -> {
            view.setOnSettings(told::add);
            view.show(NewsBench.MOTOREN_SHARE);
            return null;
        });
        await("the news of the share", () -> rows(view).getFirst().equals("[Direkt zu Mustermotoren]"));
        List<String> own = rows(view);
        assertEquals(Map.of(Part.PLACE, "", Part.BRANCH, ""), onFx(() -> Map.copyOf(view.gaps())), "the title keeps quiet about a place");

        // Another window is narrowed, and nobody turned to it: the program has just been started.
        onFx(() -> {
            view.narrow(usa);
            return null;
        });
        bench.settle();
        assertEquals(own, rows(view));
        assertEquals(List.of("Dieser Wert", "Alle Regionen"), menus(view));
        assertTrue(onFx(() -> view.aboutSecurity().getValue()), "the title names the share");

        onFx(() -> {
            view.turn();
            return null;
        });
        await("what there is about the USA", () -> !rows(view).equals(own));
        assertEquals(List.of(STUDY), rows(view).stream().filter(row -> !row.startsWith("[")).toList());
        assertEquals(List.of("Wichtiges", "USA"), menus(view));
        assertEquals(Map.of(), onFx(() -> Map.copyOf(view.gaps())));
        assertFalse(onFx(() -> view.aboutSecurity().getValue()), "and here the place alone");
        assertTrue(status(view).startsWith("1 Meldung seit Di "), status(view));

        onFx(() -> {
            view.back();
            view.show(NewsBench.PHARMA_SHARE);
            return null;
        });
        await("the next share", () -> rows(view).getFirst().equals("[Direkt zu Sample Pharma]"));
        assertEquals(List.of("Dieser Wert", "Alle Regionen"), menus(view));
        assertTrue(onFx(() -> view.aboutSecurity().getValue()));

        // The user may go to and fro in the drop-down as well: the place holds for every list, and a list without it is not far.
        onFx(() -> {
            choose((MenuButton) view.lookup("#news-scope"), "Alles");
            return null;
        });
        await("everything about the USA", () -> rows(view).equals(List.of("[Gestern]", STUDY)));
        assertFalse(onFx(() -> view.aboutSecurity().getValue()));
        onFx(() -> {
            view.narrow(MarketScope.ALL);
            return null;
        });
        await("everything", () -> rows(view).contains(MARKET) && rows(view).contains(PLANT));
        assertEquals(List.of(Scope.ALL), told.stream().map(NewsSettings::scope).toList(), "a place is no choice in the drop-down");
    }

    @Test void aRegionChosenHereHoldsForTheWindowsBesideIt() throws Exception {
        StoriesView view = bench.open(1300, 700);
        List<MarketScope> told = new ArrayList<>();
        onFx(() -> {
            view.setOnMarket(told::add);
            view.show(NewsBench.PHARMA_SHARE);
            return null;
        });
        await("the news of the share", () -> rows(view).getFirst().equals("[Direkt zu Sample Pharma]"));
        onFx(() -> {
            new PanelReader(List.of(view)).setting("Nur bestimmte Regionen").orElseThrow().set("Deutschland");
            return null;
        });
        await("Germany", () -> rows(view).contains(PLANT));
        assertFalse(rows(view).contains(STUDY));
        assertEquals(List.of(Place.country("DE", "Deutschland")), told.stream().map(MarketScope::place).toList());
        assertEquals(List.of("Wichtiges", "Deutschland"), menus(view));

        // "Dieser Wert" is one click away and leaves the other windows alone.
        onFx(() -> {
            choose((MenuButton) view.lookup("#news-scope"), "Dieser Wert");
            return null;
        });
        await("the share again", () -> rows(view).getFirst().equals("[Direkt zu Sample Pharma]"));
        assertEquals(1, told.size());

        // A country that is no region of the news, chosen elsewhere.
        onFx(() -> {
            view.narrow(MarketScope.ALL.withPlace(Place.country("JP", "Japan")));
            view.turn();
            return null;
        });
        await("no story", () -> text(empty(view)).contains("Zu „Japan“ gibt es gerade keine Meldung."));
        assertContains(text(empty(view)), "Thema verfolgen");
        assertEquals(List.of("Wichtiges", "Japan"), menus(view));
        onFx(() -> {
            choose((MenuButton) view.lookup("#news-scope"), "Meine Werte");
            return null;
        });
        await("the other way out", () -> text(empty(view)).contains("Zu „Japan“ gibt es hier gerade keine Meldung."));
        press(empty(view), "Filter löschen");
        await("the user's own shares", () -> rows(view).contains(OUTLOOK));
        assertEquals(MarketScope.ALL, told.getLast());
    }

    @Test void aLineOfBusinessNarrowsTheNewsAndASearchFindsTheRestAsWell() throws Exception {
        StockSectors sectors = new StockSectors();
        sectors.add(List.of(new StockSectors.Classified(NewsBench.PHARMA, "", Sector.HEALTH, "Pharma")));
        bench.services.provide(StockSectors.class, sectors);
        StoriesView view = bench.open(1300, 700);
        onFx(() -> {
            view.set(new NewsSettings(Scope.ALL));
            view.narrow(MarketScope.ALL.withBranch(Branch.of(Sector.HEALTH)));
            return null;
        });
        await("the news of the companies in it", () -> rows(view).equals(List.of("[Gestern]", STUDY)));
        assertEquals(List.of("Alles", "Alle Regionen"), menus(view));
        search(view, "s");
        await("the hits", () -> rows(view).equals(List.of("[Treffer zu „Gesundheit“]", STUDY, "[Weitere Treffer]", MARKET)));
        search(view, "Raumschiff");
        await("no hit", () -> text(empty(view)).contains("Zu „Raumschiff“ gibt es keine Meldung."));
    }

    /** What the two drop-downs say: whose news, and from where. */
    private static List<String> menus(StoriesView view) throws Exception {
        return onFx(() -> List.of(((MenuButton) view.lookup("#news-scope")).getText(), ((MenuButton) view.lookup("#news-regions")).getText()));
    }

    @Test void anEmptyListSaysWhyAndLeadsOut() throws Exception {
        StoriesView view = bench.open(900, 500);
        onFx(() -> {
            view.set(new NewsSettings(Scope.IMPORTANT));
            return null;
        });
        search(view, "Raumschiff");
        await("no story", () -> text(empty(view)).contains("Zu „Raumschiff“ gibt es keine Meldung."));
        assertEquals("Durchsucht sind alle gespeicherten Nachrichten seit Donnerstag, 24. Dezember.",
                onFx(() -> ((Label) list(view).getPlaceholder().lookup(".empty-sentence")).getTooltip().getText()));
        assertContains(text(empty(view)), "Thema verfolgen");

        // There is something, but not among what the filters let through.
        onFx(() -> {
            view.set(new NewsSettings(Scope.ALL).withThemes(Set.of("Zinsen")));
            return null;
        });
        search(view, "Mustermotoren");
        await("the reason", () -> text(empty(view)).contains("Zu „Mustermotoren“ passt mit diesen Filtern keine Meldung."));
        press(empty(view), "Filter löschen");
        await("the hits", () -> rows(view).equals(List.of(OUTLOOK, PLANT)));
        assertEquals("Mustermotoren", onFx(() -> ((SearchField) view.lookup("#news-search")).getText()), "the question stays");

        search(view, "");
        onFx(() -> {
            view.set(new NewsSettings(Scope.ALL).withThemes(Set.of("Zinsen")));
            return null;
        });
        await("the other reason", () -> text(empty(view)).contains("Keine Meldung passt zu deiner Auswahl."));
        press(empty(view), "Alles zeigen");
        await("all stories", () -> rows(view).contains(MARKET));
    }

    private static void search(StoriesView view, String words) throws Exception {
        onFx(() -> {
            ((SearchField) view.lookup("#news-search")).setText(words);
            return null;
        });
    }

    @Test void aSearchFindsWhatIsStoredWhereverItStands() throws Exception {
        String museum = "Mustermotoren eröffnet Museum", record = "Autobauer meldet Rekordjahr", town = "Stadtfest in Musterhausen gut besucht";
        bench.kept("k1", museum, Duration.ofDays(40), NewsBench.MOTOREN);
        bench.kept("k2", record, Duration.ofDays(60), NewsBench.MOTOREN);
        bench.kept("k3", town, Duration.ofDays(20));
        StoriesView view = bench.open(900, 700);
        onFx(() -> {
            view.set(new NewsSettings(Scope.IMPORTANT));
            return null;
        });
        await("what matters", () -> rows(view).contains(OUTLOOK));
        search(view, "mustermotoren");
        await("the oldest report", () -> rows(view).contains(record));
        // The one from two months ago does not name the company; it is about it all the same.
        assertEquals(List.of("[Wichtige Treffer]", OUTLOOK, "[Weitere Treffer]", PLANT, museum, record), rows(view));
        assertTrue(status(view).startsWith("4 Meldungen seit 31.10."), status(view));
        assertContains(onFx(() -> ((Label) view.lookup("#news-status")).getTooltip().getText()),
                "Durchsucht sind alle gespeicherten Nachrichten seit Samstag, 31. Oktober.");
        bench.click(view, museum);
        await("the article of an old report", () -> text(seen(view, "#news-reader")).contains(museum));

        // Another question takes its place, and without one the window shows its own news again, with nothing of the old days between them.
        search(view, "stadtfest");
        await("the other hit", () -> rows(view).equals(List.of("[Treffer in allen Nachrichten]", town)));
        search(view, "");
        await("what matters again", () -> rows(view).contains(OUTLOOK) && !rows(view).contains(town));
        assertFalse(rows(view).contains(museum), rows(view).toString());
    }

    @Test void whatWasBroughtInForAShareLeavesNoGapsInTheListOfEverything() throws Exception {
        String museum = "Mustermotoren eröffnet Museum", town = "Stadtfest in Musterhausen gut besucht";
        bench.kept("k1", museum, Duration.ofDays(20), NewsBench.MOTOREN);
        bench.kept("k3", town, Duration.ofDays(20));
        // So much that the end of the list is not in sight; whoever reads on to it asks for older days.
        for (int k = 0; k < 60; k++) bench.headline("m" + k, "Marktbericht Nummer " + k, Duration.ofMinutes(100 + 7 * k));
        StoriesView share = bench.open(900, 500), all = bench.open(900, 500);
        onFx(() -> {
            share.show(NewsBench.MOTOREN_SHARE);
            share.set(new NewsSettings(Scope.THIS).with(NewsPeriod.ONE_MONTH));
            all.set(new NewsSettings(Scope.ALL));
            return null;
        });
        await("the older news of the share", () -> rows(share).contains(museum));
        bench.settle();
        assertFalse(rows(share).contains(town));
        assertFalse(rows(all).contains(museum), "nobody would see that other news of that day are missing");

        onFx(() -> {
            all.set(new NewsSettings(Scope.ALL).with(NewsPeriod.ONE_MONTH));
            return null;
        });
        await("the whole month", () -> rows(all).contains(museum) && rows(all).contains(town));
    }

    private static EmptyState empty(StoriesView view) throws Exception {
        return onFx(() -> (EmptyState) list(view).getPlaceholder());
    }

    private static void press(EmptyState empty, String button) throws Exception {
        onFx(() -> {
            empty.lookupAll(".button").stream().map(ButtonBase.class::cast).filter(one -> one.getText().equals(button)).findFirst().orElseThrow().fire();
            return null;
        });
    }

    @Test void aFailingSourceIsNamedAndTakesNothingAway() throws Exception {
        bench.connected = true;
        StoriesView view = bench.open(900, 500);
        onFx(() -> {
            bench.connection.connect();
            view.set(new NewsSettings(Scope.ALL));
            return null;
        });
        await("all four events", () -> rows(view).size() == 7);
        bench.outsideFailure = "Testquelle ausgefallen";
        onFx(() -> {
            view.refresh();
            return null;
        });
        await("the failure", () -> status(view).endsWith("Drahtdienst fehlt gerade"));
        assertContains(onFx(() -> ((Label) view.lookup("#news-status")).getTooltip().getText()), "Testquelle ausgefallen");
        assertEquals(7, rows(view).size());
        assertContains(text(list(view)), "2 Quellen");

        bench.outsideFailure = "";
        bench.brokerFailure = "Feed getrennt";
        onFx(() -> {
            view.refresh();
            return null;
        });
        await("the other failure", () -> status(view).endsWith("comdirect fehlt gerade"));
        assertEquals(7, rows(view).size());
    }

    @Test void anArticleFromAnotherWindowOpensAsSoonAsItIsThere() throws Exception {
        StoriesView view = bench.open(360, 420);
        onFx(() -> {
            view.open("n9");
            return null;
        });
        bench.settle();
        assertNull(seen(view, "#news-reader"));
        bench.headline("n9", "Sample Pharma findet Käufer für Tochterfirma", Duration.ofMinutes(1), NewsBench.PHARMA);
        bench.desk.read();
        await("the article", () -> seen(view, "#news-reader") != null);
        assertContains(text(seen(view, "#news-reader")), "Sample Pharma findet Käufer für Tochterfirma");
    }

    @Test void anArticleOpenedWhileTheListIsOnItsWayStaysAlsoWithoutARowOfItsOwn() throws Exception {
        bench.headline("n9", "Sample Pharma findet Käufer für Tochterfirma", Duration.ofMinutes(1), NewsBench.PHARMA);
        StoriesView view = bench.open(360, 420);
        onFx(() -> {
            // A new window is told its security first and then which article it was opened for.
            view.show(NewsBench.MOTOREN_SHARE);
            view.open("n9");
            return null;
        });
        bench.settle();
        assertContains(text(seen(view, "#news-reader")), "Sample Pharma findet Käufer für Tochterfirma");

        // The next security the user turns to has a list of its own.
        onFx(() -> {
            view.show(null);
            return null;
        });
        await("the list", () -> seen(view, "#news-reader") == null);
    }

    @Test void theWayToThePublisherIsOneClickAway() throws Exception {
        StoriesView view = bench.open(1300, 700);
        onFx(() -> {
            view.open("n1");
            return null;
        });
        bench.settle();
        // The agency's report came through the broker, which gives no address; the other publisher has one.
        Hyperlink onward = (Hyperlink) seen(view, "#news-onward");
        assertNotNull(onward);
        assertEquals("Weiterlesen bei Beispielblatt", onward.getText());
        String reader = text(seen(view, "#news-reader"));
        assertContains(reader, "Quellen\n");
        assertContains(reader, "Agentur\n");
        assertContains(reader, "Beispielblatt\n");
    }

    @Test void anAdvisorReadsAndSetsTheWindowByItsWords() throws Exception {
        StoriesView view = bench.open(1300, 700);
        List<NewsSettings> told = new ArrayList<>();
        onFx(() -> {
            view.setOnSettings(told::add);
            PanelReader reader = new PanelReader(List.of(view));
            // The instructions of the school point at these names.
            assertEquals(List.of("Meldungen"), reader.grids().stream().map(Grid::name).toList());
            assertEquals(List.of("Welche Nachrichten", "Nur bestimmte Themen", "Nur bestimmte Regionen", "Zeitraum", "Suchen"),
                    reader.settings().stream().map(Setting::name).toList());
            assertEquals("Alle Themen", reader.setting("Nur bestimmte Themen").orElseThrow().value());
            reader.setting("Nur bestimmte Themen").orElseThrow().set("Zinsen, Unternehmen");
            assertEquals(Set.of("Zinsen", "Unternehmen"), told.getLast().themes());
            new PanelReader(List.of(view)).setting("Nur bestimmte Themen").orElseThrow().set("nur Unternehmen");
            assertEquals(Set.of("Unternehmen"), told.getLast().themes());
            new PanelReader(List.of(view)).setting("Welche Nachrichten").orElseThrow().set("Alles");
            assertEquals(Scope.ALL, told.getLast().scope());
            return null;
        });
        await("the chosen theme", () -> rows(view).contains(PLANT) && !rows(view).contains(MARKET));
    }

    /** Whoever answers questions on the news hears of the window what stands in it, also while no source answers any more. */
    @Test void theWindowTellsWhatItShows() throws Exception {
        NewsViews views = new NewsViews();
        bench.services.provide(NewsViews.class, views);
        StoriesView view = bench.open(360, 420);
        onFx(() -> {
            view.setPanel("news-1");
            view.set(new NewsSettings(Scope.ALL));
            return null;
        });
        await("everything", () -> rows(view).contains(MARKET) && !views.front().orElseThrow().onScreen().isEmpty());
        onFx(() -> {
            view.set(new NewsSettings(Scope.ALL).withThemes(Set.of("Unternehmen")));
            return null;
        });
        await("the chosen theme", () -> rows(view).contains(PLANT) && !rows(view).contains(MARKET));
        NewsViews.View moved = views.front().orElseThrow();
        assertTrue(moved.page().stories().containsAll(moved.onScreen()), "what stood there before the choice is not on screen any more");
        bench.brokerFailure = "Nicht angemeldet";
        bench.outsideFailure = "zu viele Abfragen (HTTP 429)";
        bench.desk.read();
        await("both sources refuse", () -> bench.desk.board().sources().stream().filter(NewsDesk.Source::failed).map(NewsDesk.Source::name).toList()
                .containsAll(List.of("comdirect", "Drahtdienst")));
        bench.settle();

        List<String> headlines = rows(view).stream().filter(row -> !row.startsWith("[")).toList();
        NewsViews.View told = views.front().orElseThrow();
        assertEquals("news-1", told.window());
        assertEquals(headlines, onFx(() -> told.page().stories().stream().map(view::shown).toList()));
        assertEquals(Set.of("Unternehmen"), told.filter().themes());
        assertTrue(told.visible());
        assertNull(told.open());
        assertEquals(headlines.getFirst(), onFx(() -> view.shown(told.onScreen().getFirst())));

        bench.click(view, PLANT);
        assertEquals("n4", views.front().orElseThrow().open().id());
        assertEquals(List.of(), views.front().orElseThrow().onScreen(), "the article stands in place of the list");
        onFx(() -> {
            view.close();
            return null;
        });
        assertEquals(Optional.empty(), views.front());
    }

    /** Chooses an entry of a drop-down as an advisor would. */
    private static void choose(MenuButton menu, String label) {
        for (MenuItem item : menu.getItems()) {
            if (!label.equals(item.getText())) continue;
            if (item instanceof javafx.scene.control.RadioMenuItem radio) radio.setSelected(true);
            if (item instanceof CheckMenuItem check) check.setSelected(!check.isSelected());
            item.fire();
            return;
        }
        throw new IllegalArgumentException("Zur Wahl: " + menu.getItems().stream().map(MenuItem::getText).toList());
    }
}
