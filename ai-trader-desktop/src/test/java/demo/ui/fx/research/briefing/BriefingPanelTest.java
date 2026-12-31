package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.account.AccountOverviewController;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Predicate;

import static com.aresstack.aitrader.application.briefing.BriefingCard.*;
import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The page about one security in the running program, used like somebody who has never heard of the company. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class BriefingPanelTest {
    @TempDir static Path home;
    private static DemoDesk desk;

    @BeforeAll static void start() throws Exception {
        // Half an hour after New York has opened.
        desk = DemoDesk.open(home, "2026-03-02T15:00:00Z");
    }

    @AfterAll static void stop() throws Exception {
        desk.close();
    }

    // ── The user ──────────────────────────────────────────────

    /** Opens the page and waits until every card has said something. */
    private static String open(String security) throws Exception {
        String panel = desk.run(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.STOCK_BRIEFING, desk.instrument(security), null));
        desk.run(new WorkspaceCommand.MaximizePanel(panel, true));
        settled(panel, desk.instrument(security).name());
        return panel;
    }

    private static void settled(String panel, String name) throws Exception {
        await("the page about " + name, () -> onFx(() -> texts(page(panel).lookup(".page-head")).contains(name) && !cards(panel).isEmpty()
                && cards(panel).stream().noneMatch(card -> card.lookup(".card-waiting").isVisible())));
    }

    private static Parent page(String panel) {
        return (Parent) desk.stage().getScene().getRoot().lookup("#briefing-" + panel);
    }

    private static List<Node> cards(String panel) {
        return page(panel).lookupAll(".card").stream().filter(Node::isVisible).toList();
    }

    private static Node card(String panel, BriefingCard kind) {
        return page(panel).lookup("#briefing-card-" + kind.name().toLowerCase(Locale.ROOT));
    }

    private static String answer(String panel, BriefingCard kind) throws Exception {
        return onFx(() -> ((Label) card(panel, kind).lookup(".card-answer")).getText());
    }

    private static boolean says(String panel, BriefingCard kind, String text) throws Exception {
        return onFx(() -> card(panel, kind) != null && texts(card(panel, kind)).stream().anyMatch(line -> line.contains(text)));
    }

    private static List<String> texts(Node node) {
        List<String> texts = new ArrayList<>();
        for (Labeled label : labels(node, label -> true)) if (label.getText() != null && !label.getText().isBlank()) texts.add(label.getText());
        return texts;
    }

    /** Everything written below a node that can be seen. */
    private static List<Labeled> labels(Node node, Predicate<Labeled> which) {
        List<Labeled> found = new ArrayList<>();
        if (node == null || !node.isVisible()) return found;
        if (node instanceof Labeled label && which.test(label)) found.add(label);
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) found.addAll(labels(child, which));
        return found;
    }

    private static void click(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (at instanceof ButtonBase button) {
                button.fire();
                return;
            }
            if (at.getOnMouseClicked() == null) continue;
            at.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 3, 3, 3, 3, MouseButton.PRIMARY, 1, false, false, false, false, false, false, false, true, false, true, null));
            return;
        }
        fail("nothing to click at " + node);
    }

    /** Clicks what carries this text. */
    private static void click(Node in, String text) throws Exception {
        onFx(() -> {
            click(labels(in, label -> label.getText() != null && label.getText().contains(text)).getFirst());
            return null;
        });
    }

    // ── What he sees and does ─────────────────────────────────

    @Test void aBeginnerUnderstandsAnUnknownAmericanShare() throws Exception {
        String panel = open("DEMO-ARVX");
        await("the news", () -> says(panel, NEWS, "Arvenix Systems"));
        List<String> head = onFx(() -> texts(page(panel).lookup(".page-head")));
        assertTrue(head.contains("Verkauft Bürosoftware im Abo und vermietet Rechenleistung aus eigenen Rechenzentren."), "what the company does: " + head);
        assertTrue(head.stream().anyMatch(text -> text.matches("4\\d\\d,\\d\\d \\$")), "what it costs: " + head);

        assertEquals(List.of("Warum bewegt sie sich?", "Teuer oder günstig?", "Läuft das Geschäft?", "Was steht an?", "Was sagen andere?", "Nachrichten",
                "Weltlage", "Stärken und Schwächen", "Ähnliche Werte", "Meine Position", "Notizen"), onFx(() -> cards(panel).stream().map(card -> ((Label) card.lookup(".card-title")).getText()).toList()));
        assertFalse(answer(panel, REASON).isBlank());
        assertTrue(says(panel, REASON, "Software") && says(panel, REASON, "Demo-US-Index"), "alone, with its industry or with the market");
        // The invented price moves from day to day, and with it which of the three answers is right.
        assertTrue(List.of("Eher günstig", "Etwa wie üblich bewertet", "Eher teuer").contains(answer(panel, VALUATION)), answer(panel, VALUATION));
        assertEquals("Ja, Umsatz und Gewinn wachsen", answer(panel, BUSINESS));
        assertTrue(answer(panel, AHEAD).startsWith("Quartalszahlen"), answer(panel, AHEAD));
        await("what the last figures did to the price", () -> onFx(() -> texts(card(panel, AHEAD)).stream().anyMatch(text -> text.matches("Zuletzt am 7\\. Januar .+ erwartet, Kurs danach [+−]\\d.* %"))));
        assertEquals(8, onFx(() -> card(panel, AHEAD).lookupAll(".reaction-bars .bar").size()), "two years of reports");
        assertTrue(answer(panel, OPINIONS).contains("raten"), answer(panel, OPINIONS));

        // Nothing a beginner has to puzzle over: no ids, no other notation, no words that are cut off.
        List<String> all = onFx(() -> texts(page(panel)));
        assertTrue(all.stream().noneMatch(text -> text.contains("DEMO-ARVX") || text.matches(".*\\d{4}-\\d\\d-\\d\\d.*") || text.matches(".*\\d\\.\\d+ %.*") || text.contains("null")), all.toString());
        List<String> cut = onFx(() -> labels(page(panel), label -> !label.isWrapText() && label.getWidth() > 0 && label.getWidth() + 1 < label.prefWidth(-1)
                && label.getParent().getStyleClass().stream().noneMatch("rows"::equals)).stream().map(Labeled::getText).toList());
        assertTrue(cut.stream().allMatch(text -> onlyInPeers(panel, text)), "cut off: " + cut);
        desk.shot("briefing-us-share.png");
    }

    /** What is said about the world leads to the event on the globe. */
    @Test void theCardAboutTheWorldLeadsToTheEvent() throws Exception {
        String panel = open("DEMO-LMOD");
        await("the events", () -> says(panel, WORLD, "US-Zölle auf Halbleiter"));
        assertTrue(answer(panel, WORLD).matches("(Eher |)(Gegenwind|Rückenwind)[: ].*|Gemischt: .*"), answer(panel, WORLD));
        assertTrue(onFx(() -> texts(card(panel, WORLD)).stream().anyMatch(text -> text.replace('\u00a0', ' ').equals("Umsatz: China 22 %, Taiwan 14 %"))), "and where it does business");
        click(card(panel, WORLD), "Seltene Erden");
        await("the event in the world window", () -> onFx(() -> desk.stage().getScene().getRoot().lookup("#world-title") instanceof Label title
                && title.getText().equals("Seltene Erden und kritische Rohstoffe") && title.getScene() != null));
        desk.run(new WorkspaceCommand.ClosePanel(onFx(() -> desk.workspace().state().panelOfKind(PanelKind.WORLD).orElseThrow().panelId())));
    }

    /** Long names of other companies may end early, where the room goes to their figures. */
    private static boolean onlyInPeers(String panel, String text) {
        try {
            return says(panel, PEERS, text);
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    @Test void cardsAreHiddenMovedAndComeBack() throws Exception {
        String panel = open("DEMO-A");
        BriefingPanel page = onFx(() -> (BriefingPanel) ((Card) cards(panel).getFirst()).page());
        List<BriefingCard> before = onFx(() -> page.shownCards().stream().map(Card::kind).toList());
        assertEquals(REASON, before.getFirst());
        onFx(() -> {
            page.hide(PEERS);
            page.move(NOTES, REASON);
            page.step(BUSINESS, -1);
            return null;
        });
        List<BriefingCard> after = onFx(() -> page.shownCards().stream().map(Card::kind).toList());
        assertEquals(List.of(NOTES, REASON, BUSINESS, VALUATION), after.subList(0, 4));
        assertFalse(after.contains(PEERS));
        assertTrue(onFx(() -> cards(panel).stream().noneMatch(card -> card.getId().endsWith("peers"))));
        // Another window with another security has the same order at once.
        String other = open("DEMO-B");
        assertEquals("briefing-card-notes", onFx(() -> cards(other).getFirst().getId()));
        onFx(() -> {
            page.options().stream().filter(item -> "Karten wie am Anfang".equals(item.getText())).findFirst().orElseThrow().fire();
            return null;
        });
        assertEquals(before, onFx(() -> page.shownCards().stream().map(Card::kind).toList()));
    }

    @Test void aClickOnASimilarCompanyShowsItHere() throws Exception {
        String panel = open("DEMO-ARVX");
        await("similar companies", () -> onFx(() -> texts(card(panel, PEERS)).contains("Cygnora Security")));
        onFx(() -> {
            // The name lets the click through to its row.
            Node name = labels(card(panel, PEERS), label -> "Cygnora Security".equals(label.getText())).getFirst();
            Node row = name.getParent().getChildrenUnmodifiable().stream().filter(node -> node.getOnMouseClicked() != null && Math.abs(node.getLayoutY() - name.getLayoutY()) < 12).findFirst().orElseThrow();
            click(row);
            return null;
        });
        settled(panel, "Cygnora Security");
        await("the way back", () -> says(panel, PEERS, "Arvenix Systems"));
    }

    /** An American share at a German venue: everything about its price in euros, at home everything in dollars. */
    @Test void allPricesOfThePageAreInTheCurrencyOfTheOneInItsHead() throws Exception {
        String home = open("DEMO-RLBN");
        await("dollars everywhere", () -> speaks(home, "$", "€"));
        Instrument share = desk.instrument("DEMO-RLBN");
        String abroad = desk.run(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.STOCK_BRIEFING, share, DemoMarket.listing(share, DemoMarket.EVENING_VENUE)));
        desk.run(new WorkspaceCommand.MaximizePanel(abroad, true));
        settled(abroad, share.name());
        await("euros everywhere", () -> speaks(abroad, "€", "$"));
        // The price lies within the range below it, and the words say how far below the high.
        List<String> head = onFx(() -> texts(page(abroad).lookup(".page-head")));
        assertTrue(head.stream().anyMatch(text -> text.matches("\\d+(,\\d)? % unter dem Hoch|am (Hoch|Tief)")), head.toString());
        desk.shot("briefing-us-share-in-euros.png");
    }

    /** Whether the price, its range and the similar companies carry this sign, and none of them the other one. */
    private static boolean speaks(String panel, String sign, String other) throws Exception {
        return onFx(() -> {
            List<String> head = texts(page(panel).lookup(".page-head")), peers = texts(card(panel, PEERS));
            long signed = head.stream().filter(text -> text.matches("[\\d.]+,\\d\\d \\" + sign)).count();
            return signed >= 2 && peers.stream().anyMatch(text -> text.endsWith(" " + sign))
                    && head.stream().noneMatch(text -> text.contains(other)) && peers.stream().noneMatch(text -> text.contains(other));
        });
    }

    /** The same words as in the news window. */
    @Test void foreignHeadlinesAreShownInGerman() throws Exception {
        String panel = open("DEMO-RLBN");
        await("the German headline", () -> says(panel, NEWS, "Erfundene Meldung: Railbourne"));
        assertTrue(onFx(() -> texts(page(panel))).stream().noneMatch(text -> text.contains("Simulated headline")), "no English one is left");
    }

    @Test void aNoteIsKeptAndCanBeTakenBack() throws Exception {
        String panel = open("DEMO-C");
        onFx(() -> {
            TextField entry = (TextField) card(panel, NOTES).lookup("#briefing-card-notes-entry");
            entry.setText("Wartet auf die Zahlen im April");
            entry.fireEvent(new javafx.event.ActionEvent());
            return null;
        });
        await("the note", () -> says(panel, NOTES, "Wartet auf die Zahlen im April"));
        String again = open("DEMO-C");
        assertTrue(says(again, NOTES, "Wartet auf die Zahlen im April"));
        onFx(() -> {
            click(card(again, NOTES).lookup(".note-delete"));
            return null;
        });
        await("the way back", () -> says(again, NOTES, "Rückgängig"));
        assertFalse(says(again, NOTES, "Wartet auf"));
        click(card(again, NOTES), "Rückgängig");
        await("the note is back", () -> says(again, NOTES, "Wartet auf die Zahlen im April"));
    }

    @Test void aWarrantTellsTheStoryOfTheShareBehindIt() throws Exception {
        String panel = open("DEMO-DC1");
        await("how it stands", () -> says(panel, PRODUCT, "ohne dass du Verlust machst"));
        assertEquals("Umsatz steht, der Gewinn steigt", answer(panel, BUSINESS), "the business of the share");
        await("the reports of the share", () -> says(panel, AHEAD, "Üblich nach Zahlen: ±"));
        assertEquals("Du hast 1.000 Stück", answer(panel, POSITION));
        // The name of the share is the way to its own page.
        click(page(panel).lookup(".page-head"), "Demo Industrie AG");
        settled(panel, "Demo Industrie AG");
        await("the warrant in the depot", () -> says(panel, POSITION, "Discount-Call"));
        await("what it has gained", () -> onFx(() -> texts(card(panel, POSITION)).stream().anyMatch(text -> text.matches("[+−]\\d.* %"))));
        click(card(panel, POSITION), "Discount-Call");
        settled(panel, "Demo Discount-Call 1");
    }

    /** Play money and real money each keep their own line, whichever account the windows show. */
    @Test void aPositionSaysInWhichAccountItLies() throws Exception {
        String warrant = open("DEMO-DC1");
        assertEquals("Du hast 1.000 Stück", answer(warrant, POSITION));
        assertTrue(says(warrant, POSITION, "Übungskonto") && says(warrant, POSITION, "200 Stück"), "the other account is not forgotten");
        assertTrue(says(warrant, POSITION, "Turbo Long 90,00 €"), "another one on the same share");
        AccountOverviewController accounts = desk.context().accountOverview();
        AccountId before = onFx(() -> accounts.selectedProperty().get());
        try {
            onFx(() -> {
                accounts.select(accounts.practice().orElseThrow().ownAccounts().getFirst());
                return null;
            });
            await("the practice account comes first", () -> answer(warrant, POSITION).equals("Du hast im Übungskonto 200 Stück"));
            assertTrue(says(warrant, POSITION, "Depot") && says(warrant, POSITION, "1.000 Stück"));
        } finally {
            onFx(() -> {
                accounts.select(before);
                return null;
            });
        }
        assertEquals("Du hast nichts davon, kein Alarm", answer(open("DEMO-ARVX"), POSITION));
        assertEquals("Du hast keinen Schein darauf, kein Alarm", answer(open("DEMO-IX"), POSITION));

        String share = open("DEMO-US");
        assertEquals("Du hast im Übungskonto 8 Stück", answer(share, POSITION));
        await("how it stands", () -> onFx(() -> texts(card(share, POSITION)).stream().anyMatch(text -> text.matches("Wert [\\d.]+,\\d\\d €"))));
        click(card(share, POSITION), "Wert ");
        await("the list of the positions opens at this one", () -> onFx(() -> desk.stage().getScene().getRoot().lookup("#position-detail") instanceof Parent detail && texts(detail).contains("Demo US Corp")));
    }

    @Test void theMenuOfAWarrantCarriesItsOwnPriceAndNotTheOneOfTheShare() throws Exception {
        String panel = open("DEMO-DC1");
        await("what the warrant costs", () -> onFx(() -> !costs(panel).isBlank()));
        // Read at once: the invented price goes on running.
        onFx(() -> {
            String price = costs(panel).replace("\u00a0", " ").replace(" €", "");
            ((ButtonBase) page(panel).lookup("#briefing-more")).fire();
            ContextMenu menu = Window.getWindows().stream().filter(window -> window instanceof ContextMenu && window.isShowing()).map(ContextMenu.class::cast).findFirst().orElseThrow();
            List<String> entries = menu.getItems().stream().map(MenuItem::getText).filter(Objects::nonNull).toList();
            menu.hide();
            assertTrue(entries.contains("Im Übungskonto kaufen zu " + price), price + " in " + entries);
            assertTrue(entries.stream().anyMatch(entry -> entry.startsWith("Alarm bei " + price)), price + " in " + entries);
            return null;
        });
    }

    private static String costs(String panel) {
        return ((Label) page(panel).lookup(".page-price")).getText();
    }

    @Test void theUserNamesTheUnderlyingOnce() throws Exception {
        String panel = open("DEMO-DC5");
        await("the choice", () -> onFx(() -> card(panel, PRODUCT).lookup("#product-choice") instanceof ComboBox<?> choice && choice.isVisible() && choice.getItems().size() == 2));
        assertEquals(List.of("briefing-card-product", "briefing-card-position", "briefing-card-notes"), onFx(() -> cards(panel).stream().map(Node::getId).toList()),
                "no questions about a company nobody knows yet");
        onFx(() -> {
            ((ComboBox<?>) card(panel, PRODUCT).lookup("#product-choice")).getSelectionModel().select(0);
            return null;
        });
        await("the share behind it", () -> onFx(() -> card(panel, BUSINESS) != null && card(panel, BUSINESS).isVisible()));
    }

    @Test void anIndexAndAFundAnswerOtherQuestions() throws Exception {
        String index = open("DEMO-USIX");
        await("its members", () -> says(index, MEMBERS, "60 Werte"));
        assertTrue(says(index, MOVERS, "Gewinner"));
        assertNull(onFx(() -> card(index, OPINIONS)), "nobody rates an index");
        assertFalse(answer(index, REASON).contains("Gewinn je Aktie"), "figures of a member are not those of the index: " + answer(index, REASON));

        String fund = open("DEMO-ETF1");
        await("its costs", () -> says(fund, FUND, "im Jahr"));
        assertTrue(says(fund, FUND, "MSCI World Index"));
        assertNull(onFx(() -> card(fund, BUSINESS)));
    }
}
