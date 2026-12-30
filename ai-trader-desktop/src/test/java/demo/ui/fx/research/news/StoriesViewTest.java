package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.story.StoryFilter.Scope;
import com.aresstack.aitrader.application.workspace.PanelSettings.NewsSettings;
import com.aresstack.aitrader.domain.NewsPeriod;
import demo.ui.fx.present.Grid;
import demo.ui.fx.present.PanelReader;
import demo.ui.fx.present.Setting;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.SearchField;
import javafx.scene.Node;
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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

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
        bench = new NewsBench(java.time.Instant.parse("2026-12-29T21:00:00Z"));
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

    @Test void twoWindowsKeepTheirOwnFilters() throws Exception {
        StoriesView one = bench.open(900, 500), other = bench.open(900, 500);
        List<NewsSettings> told = new ArrayList<>();
        onFx(() -> {
            one.setOnSettings(told::add);
            one.set(new NewsSettings(Scope.ALL, NewsPeriod.TODAY, Set.of(), Set.of(), Set.of()));
            other.set(new NewsSettings(Scope.ALL, NewsPeriod.ALL, Set.of("Agentur"), Set.of(), Set.of()));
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

    @Test void anEmptyListSaysWhyAndLeadsOut() throws Exception {
        StoriesView view = bench.open(900, 500);
        onFx(() -> {
            view.set(new NewsSettings(Scope.IMPORTANT));
            ((SearchField) view.lookup("#news-search")).setText("Raumschiff");
            return null;
        });
        await("no story", () -> onFx(() -> list(view).getItems().isEmpty()));
        assertContains(text(empty(view)), "Zu „Raumschiff“ gibt es hier keine Meldung.");
        press(empty(view), "Überall suchen");
        await("a search elsewhere", () -> text(empty(view)).contains("Thema verfolgen"));
        assertEquals("Alles", onFx(() -> ((MenuButton) view.lookup("#news-scope")).getText()));

        onFx(() -> {
            view.set(new NewsSettings(Scope.ALL).withThemes(Set.of("Zinsen")));
            return null;
        });
        await("the reason", () -> text(empty(view)).contains("Keine Meldung passt zu deiner Auswahl."));
        press(empty(view), "Alles zeigen");
        await("all stories", () -> rows(view).contains(OUTLOOK));
        assertEquals("", onFx(() -> ((SearchField) view.lookup("#news-search")).getText()));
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
