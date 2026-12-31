package demo.ui.fx.notify;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The cards, the bell and what makes itself heard, used as a user does. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class NoticeCenterTest {
    private static final Instant NOW = Instant.parse("2026-03-02T11:30:00Z");
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instrument DEMO = new Instrument("DEMO-A", "Demo Industrie AG", "Xetra", "EUR");

    /** The wall clock, moved by the test. */
    private static final class Wall extends Clock {
        volatile Instant now = NOW;

        @Override public ZoneId getZone() {
            return BERLIN;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    }

    private final List<String> heard = new CopyOnWriteArrayList<>();
    private final Notifications notifications = new Notifications();
    private final NoticeHistory history = new NoticeHistory(null, Runnable::run);
    private final NoticeSettings settings = new NoticeSettings();
    private final Wall wall = new Wall();
    private NoticeCenter center;
    private Stage stage;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        NoticeSignals signals = new NoticeSignals() {
            @Override public void sound(String sound, Notice.Move move) {
                heard.add("sound " + sound + " " + move);
            }

            @Override public void say(String advisor, String words) {
                heard.add(advisor + ": " + words);
            }

            @Override public void system(String title, String text, Runnable clicked) {
                heard.add("system " + title);
            }

            @Override public String systemProblem() {
                return "";
            }

            @Override public void close() {
            }
        };
        onFx(() -> {
            center = new NoticeCenter(notifications, history, settings, Clock.fixed(NOW, BERLIN), wall, signals,
                    new NoticeCenter.Timing(Duration.millis(700), Duration.hours(1)));
            stage = new Stage();
            BorderPane root = new BorderPane(new Label("Demo"));
            HBox bar = new HBox(center.bell());
            bar.getStyleClass().add("title-bar");
            bar.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
            HBox status = new HBox(new Label("Demo-Konto"));
            status.setMinHeight(26);
            root.setTop(bar);
            root.setBottom(status);
            Scene scene = new Scene(root, 900, 640);
            ThemeManager.get().style(scene);
            stage.setScene(scene);
            stage.show();
            stage.requestFocus();
            center.attach(stage, root, status);
            return null;
        });
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            center.close();
            stage.close();
            return null;
        });
    }

    private static Notice alarm(String id, List<String> opened) {
        return new Notice(id, Notice.Kind.ALARM, "Demo Industrie AG unter 98,50 €", "98,42 €, −1,8 % heute", DEMO, NOW, () -> opened.add(id))
                .moving(Notice.Move.DOWN).saying("Demo Industrie ist unter 98 Euro 50 gefallen.");
    }

    @Test void anAlarmStandsAndRingsUntilItsCardIsClicked() throws Exception {
        List<String> opened = new CopyOnWriteArrayList<>();
        notifications.tell(alarm("a", opened));
        await("the card is up", () -> onFx(() -> center.shown().size() == 1));
        assertEquals(List.of("sound glockenspiel DOWN", "handel: Demo Industrie ist unter 98 Euro 50 gefallen."), heard);
        assertTrue(onFx(() -> dotted()));
        assertTrue(onFx(() -> !card("a").getStyleClass().contains("missing")));

        // Nobody reacts: it rings again after a minute, but is not read aloud a second time.
        heard.clear();
        wall.now = NOW.plusSeconds(61);
        onFx(() -> { center.tickNow(); return null; });
        assertEquals(List.of("sound glockenspiel DOWN"), heard.stream().filter(what -> !what.startsWith("system")).toList());

        shot("notice-card-metal.png");
        onFx(() -> { click(card("a")); return null; });
        assertEquals(List.of("a"), opened, "the click goes to the place");
        assertEquals(List.of(), onFx(center::shown));
        assertFalse(onFx(this::dotted));
        heard.clear();
        wall.now = NOW.plusSeconds(3600);
        onFx(() -> { center.tickNow(); return null; });
        assertEquals(List.of(), heard, "it was seen, so it is silent");
    }

    /** While a lesson runs its bar lies above the status bar. */
    @Test void aCardStandsAboveEveryBarAtTheLowerEdge() throws Exception {
        notifications.tell(alarm("a", new CopyOnWriteArrayList<>()));
        await("the card is up", () -> onFx(() -> center.shown().size() == 1));
        Region joined = onFx(() -> {
            BorderPane root = (BorderPane) stage.getScene().getRoot();
            Node status = root.getBottom();
            Region bar = new Region();
            bar.setMinHeight(48);
            root.setBottom(null);
            root.setBottom(new VBox(bar, status));
            return bar;
        });
        await("it stands above both", () -> onFx(() -> joined.getHeight() == 48
                && card("a").localToScene(card("a").getLayoutBounds()).getMaxY() <= joined.localToScene(0, 0).getY()));
    }

    @Test void whatIsFoundOutMeanwhileJoinsTheCardWithoutASound() throws Exception {
        List<String> opened = new CopyOnWriteArrayList<>();
        Notice alarm = alarm("a", opened).offering(Notice.Action.of("Verkaufen", () -> opened.add("sell")));
        notifications.tell(alarm);
        await("the card is up", () -> onFx(() -> center.shown().size() == 1));
        Node card = onFx(() -> card("a")), sell = onFx(() -> card("a").lookup(".notice-action"));
        double before = onFx(() -> { stage.getScene().getRoot().layout(); return card.getLayoutBounds().getHeight(); });
        heard.clear();
        notifications.amend(alarm.reading("98,42 €, −1,8 % heute\nDein Call 100,00 €: 1,20 €, −22 % seit dem Kauf\n06:35 gemeldet: Demo Industrie senkt die Prognose"));
        await("the card says more", () -> onFx(() -> card("a").lookupAll(".label").stream().anyMatch(label -> ((Label) label).getText().contains("06:35 gemeldet"))));
        shot("notice-amended-metal.png");
        assertEquals(card, onFx(() -> card("a")), "it is still the same card");
        assertEquals(sell, onFx(() -> card("a").lookup(".notice-action")), "whoever was about to press the button still does");
        assertTrue(onFx(() -> card.getLayoutBounds().getHeight()) > before + 20, "it has grown with what it says");
        assertEquals(List.of(), heard);
        assertTrue(history.entries().getFirst().notice().text().contains("06:35 gemeldet"));
        assertEquals(1, history.unread());

        // The card is gone; the history still learns about it, and what was read stays read.
        onFx(() -> { click(card); return null; });
        notifications.amend(alarm.reading("Mehr dazu"));
        await("the history knows", () -> history.entries().getFirst().notice().text().equals("Mehr dazu"));
        assertEquals(List.of(), onFx(center::shown));
        assertEquals(0, history.unread());
    }

    @Test void aPassingNoticeLeavesByItselfAndWaitsInTheHistory() throws Exception {
        notifications.tell(new Notice("order", Notice.Kind.ORDER, "Kauf ausgeführt", "10 Demo Industrie AG zu 98,42 €", NOW));
        await("the card is up", () -> onFx(() -> center.shown().size() == 1));
        await("it leaves", () -> onFx(() -> center.shown().isEmpty()));
        assertTrue(onFx(this::dotted), "nobody has read it");
        onFx(() -> { bell().fire(); return null; });
        assertTrue(onFx(() -> bell().isOpen()));
        assertFalse(onFx(this::dotted), "opening the history is reading it");
        assertEquals(1, onFx(() -> bell().view().lookupAll(".notice-row.new").size()), "what was new still stands out");
        onFx(() -> { bell().close(); return null; });
    }

    @Test void theHistoryListsByDayAndLeadsToThePlace() throws Exception {
        List<String> opened = new CopyOnWriteArrayList<>();
        history.add(new Notice("old", Notice.Kind.REPORT, "Bericht zu Demo Halbleiter ist fertig", "", null, NOW.minusSeconds(86_400), null), true);
        history.add(new Notice("older", Notice.Kind.NEWS, "Demo Pharma legt Zahlen vor", "Der Umsatz stieg um 4 Prozent, das Ergebnis lag über den Erwartungen der "
                + "Analysten.", null, NOW.minusSeconds(3 * 86_400), null), true);
        notifications.tell(alarm("a", opened));
        notifications.tell(alarm("b", opened));
        await("both cards are up", () -> onFx(() -> center.shown().size() == 2));
        onFx(() -> { bell().fire(); return null; });
        assertEquals(List.of("Heute", "Gestern", "Freitag, 27. Februar"), onFx(() -> bell().view().lookupAll(".notice-day").stream()
                .map(node -> ((Label) node).getText()).toList()));
        assertEquals(List.of(), onFx(center::shown), "the cards said the same");
        onFx(() -> {
            UiPreview.write(bell().view(), "notice-history-metal.png");
            ThemeManager.get().preview(Theme.DARK);
            bell().view().applyCss();
            UiPreview.write(bell().view(), "notice-history-dark.png");
            return null;
        });
        onFx(() -> { click(bell().view().lookup(".notice-row.opens")); return null; });
        assertEquals(1, opened.size());
        assertFalse(onFx(() -> bell().isOpen()));
    }

    @Test void inTheQuietHoursOnlyTheCardAppearsAndTheAlarmRingsWhenTheyAreOver() throws Exception {
        settings.change(choice -> choice.withQuiet(true, LocalTime.of(12, 0), LocalTime.of(13, 0)));
        notifications.tell(alarm("a", new CopyOnWriteArrayList<>()));
        await("the card is up", () -> onFx(() -> center.shown().size() == 1));
        onFx(() -> { center.tickNow(); return null; });
        assertEquals(List.of(), heard);
        wall.now = Instant.parse("2026-03-02T12:01:00Z");
        onFx(() -> { center.tickNow(); return null; });
        assertTrue(heard.contains("sound glockenspiel DOWN"), heard.toString());
    }

    @Test void whatCanBeDoneAboutItStandsInTheCard() throws Exception {
        List<String> done = new CopyOnWriteArrayList<>();
        center.mention(new Notice("set", Notice.Kind.INFO, "Alarm gesetzt", "Demo Industrie AG unter 98,50 €", NOW)
                .offering(Notice.Action.of("Rückgängig", () -> done.add("undo"))), true);
        notifications.tell(alarm("a", new CopyOnWriteArrayList<>()).offering(Notice.Action.menu("Später",
                Notice.Action.of("In 5 Minuten", () -> done.add("5")), Notice.Action.of("In 15 Minuten", () -> done.add("15")))));
        await("both cards are up", () -> onFx(() -> center.shown().size() == 2));
        shot("notice-actions-metal.png");
        onFx(() -> {
            ThemeManager.get().preview(Theme.DARK);
            return null;
        });
        shot("notice-actions-dark.png");
        onFx(() -> {
            ((Button) card("set").lookup(".notice-action")).fire();
            ((MenuButton) card("a").lookup(".notice-action")).getItems().get(1).fire();
            return null;
        });
        assertEquals(List.of("undo", "15"), done);
        assertEquals(List.of(), onFx(center::shown));
        assertEquals(List.of("a"), history.entries().stream().map(entry -> entry.notice().id()).toList(), "a mention is not kept");
    }

    @Test void severalThingsOnOneCardAreGoneToOneByOne() throws Exception {
        List<String> opened = new CopyOnWriteArrayList<>();
        Notice several = new Notice("list", Notice.Kind.ALARM, "3 Alarme aus „Meine Werte“", "", null, NOW, () -> opened.add("all"));
        List<Notice.Line> lines = new java.util.ArrayList<>(List.of(
                new Notice.Line("Demo Handel AG −5,2 %, 12:28 Uhr", () -> opened.add("Handel")),
                new Notice.Line("Demo Versicherung Holding Gesellschaft AG −5,0 %, 12:29 Uhr", () -> opened.add("Versicherung")),
                new Notice.Line("Demo Chemie AG −6,1 %, 12:30 Uhr", () -> opened.add("Chemie"))));
        notifications.tell(several.about(lines));
        await("the card is up", () -> onFx(() -> center.shown().size() == 1));
        assertEquals("Demo Handel AG −5,2 %, 12:28 Uhr", history.entries().getFirst().notice().text().split("\n\n")[0], "the history says the same in one piece");
        shot("notice-several-metal.png");
        Node card = onFx(() -> card("list"));
        Node second = onFx(() -> lines(card).get(1));
        onFx(() -> { click(second); return null; });
        assertEquals(List.of("Versicherung"), opened);
        assertEquals(1, onFx(center::shown).size(), "the others are still there");

        // Whoever told it says what is left; the lines stay the same nodes, so that a click begun on one ends on it.
        lines.remove(1);
        notifications.amend(new Notice("list", Notice.Kind.ALARM, "2 Alarme aus „Meine Werte“", "", null, NOW.plusSeconds(60), several.open()).about(lines));
        await("a line less", () -> onFx(() -> lines(card).size() == 2));
        assertEquals(List.of("2 Alarme aus „Meine Werte“", "12:31"), onFx(() -> List.of(((Label) card.lookup(".notice-title")).getText(), ((Label) card.lookup(".notice-time")).getText())));
        onFx(() -> { click(second); return null; });
        assertEquals(List.of("Versicherung", "Chemie"), opened);
        assertEquals(1, onFx(center::shown).size());
        onFx(() -> { click(card); return null; });
        assertEquals(List.of("Versicherung", "Chemie", "all"), opened);
        assertEquals(List.of(), onFx(center::shown));
    }

    private static List<Node> lines(Node card) {
        return List.copyOf(((VBox) card.lookup(".notice-lines")).getChildren());
    }

    @Test void moreThanFitWaitBehindALine() throws Exception {
        for (int at = 1; at <= 7; at++) notifications.tell(alarm("a" + at, new CopyOnWriteArrayList<>()));
        await("all are told", () -> onFx(() -> center.shown().size() == 7));
        assertEquals(1, heard.stream().filter(what -> what.startsWith("sound")).count(), "alarms of one moment ring once");
        List<String> up = onFx(() -> center.up().stream().map(Notice::id).toList());
        assertEquals("a7", up.getLast(), "the newest is always there");
        assertTrue(up.size() > 1 && up.size() < 5, up.toString());
        assertEquals(7 - up.size() + " weitere", onFx(() -> ((Button) stage.getScene().lookup(".notice-more")).getText()));
        shot("notice-many-metal.png");
        double covered = onFx(() -> up.stream().mapToDouble(id -> card(id).getLayoutBounds().getHeight()).sum()) / 640;
        assertTrue(covered < 0.37, "they cover " + covered + " of the window");
        onFx(() -> { stage.setHeight(1000); return null; });
        await("a higher window has room for more", () -> onFx(() -> center.up().size() > up.size()));
        onFx(() -> { stage.setHeight(300); return null; });
        await("a low one only for the newest", () -> onFx(() -> center.up().stream().map(Notice::id).toList()).equals(List.of("a7")));
        onFx(() -> { ((Button) stage.getScene().lookup(".notice-more")).fire(); return null; });
        assertTrue(onFx(() -> bell().isOpen()));
        assertEquals(List.of(), onFx(center::shown));
        onFx(() -> { bell().close(); return null; });
    }

    @Test void whatOnlyPassesWaitsForRoomAndAnAlarmDoesNot() throws Exception {
        onFx(() -> { stage.setHeight(300); return null; });
        for (String id : List.of("one", "two")) notifications.tell(new Notice(id, Notice.Kind.INFO, "Hinweis " + id, "Gut zu wissen", NOW));
        await("the newer one is up", () -> onFx(() -> center.up().stream().map(Notice::id).toList()).equals(List.of("two")));
        await("then the other one, which nobody could read so far", () -> onFx(() -> center.up().stream().map(Notice::id).toList()).equals(List.of("one")));
        await("both have gone", () -> onFx(() -> center.shown().isEmpty()));

        onFx(() -> { stage.setHeight(640); return null; });
        notifications.tell(alarm("alarm", new CopyOnWriteArrayList<>()));
        for (String id : List.of("a", "b", "c", "d", "e")) notifications.tell(new Notice(id, Notice.Kind.INFO, "Hinweis " + id, "Gut zu wissen", NOW));
        await("all are told", () -> onFx(() -> center.shown().size() == 6));
        List<String> up = onFx(() -> center.up().stream().map(Notice::id).toList());
        assertEquals("alarm", up.getFirst(), "what wants to be confirmed is not pushed away: " + up);
        assertEquals("e", up.getLast());
        assertTrue(up.size() < 6, up.toString());
    }

    @Test void whatIsSettledElsewhereLeavesTheScreen() throws Exception {
        notifications.tell(alarm("a", new CopyOnWriteArrayList<>()));
        await("the card is up", () -> onFx(() -> center.shown().size() == 1));
        notifications.settle("a");
        await("it is gone", () -> onFx(() -> center.shown().isEmpty()));
        assertEquals(0, history.unread());
    }

    private NoticeBell bell() {
        return (NoticeBell) center.bell();
    }

    private boolean dotted() {
        return bell().dotted();
    }

    private Node card(String id) {
        return stage.getScene().getRoot().lookupAll(".notice-card").stream().filter(node -> ((NoticeCard) node).notice().id().equals(id))
                .findFirst().orElseThrow();
    }

    private static void click(Node node) {
        node.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1, false, false, false, false, true, false,
                false, true, false, true, null));
    }

    private void shot(String name) throws Exception {
        Thread.sleep(350);
        onFx(() -> {
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            UiPreview.write(stage.getScene().getRoot(), name);
            return null;
        });
    }
}
