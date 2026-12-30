package demo.ui.fx.settings;

import demo.ui.fx.notify.NoticeSettings;
import demo.ui.fx.present.GuidedWindow;
import javafx.event.Event;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** The settings as an advisor explains them: every setting is found and framed, nothing typed gets out, and the user alone enters something. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SettingsGuideTest extends PagesOnScreen {
    private Stage desk;
    private SettingsWindow window;
    private SettingsGuide guide;

    @BeforeEach void open() throws Exception {
        desk = onFx(() -> {
            Stage created = new Stage();
            created.setScene(new Scene(new StackPane(), 1400, 900));
            created.setX(200);
            created.setY(80);
            created.show();
            return created;
        });
        window = new SettingsWindow(stores.pages()::create);
        guide = new SettingsGuide(window, () -> desk);
        settle();
    }

    @AfterEach void closeDesk() throws Exception {
        onFx(() -> {
            window.open().ifPresent(view -> view.dialog.close());
            desk.close();
            return null;
        });
    }

    /** Opens the settings for an advisor and gives the test what it needs to look into them. */
    private void show(String target) throws Exception {
        onFx(() -> {
            guide.open(target, null);
            dialog = window.open().orElseThrow().dialog;
            return null;
        });
        settle();
    }

    private String read(String containing) throws Exception {
        return onFx(() -> guide.read(containing));
    }

    private String refused(String target, String value) throws Exception {
        return onFx(() -> assertThrows(IllegalArgumentException.class, () -> guide.check(target, value)).getMessage());
    }

    /** Whoever adds a setting: it needs a name the user reads, and one name at most once on its card. */
    @Test void everySettingIsFoundByItsWayAndFramed() throws Exception {
        show("");
        for (SettingsPage page : pages()) {
            // The whole way, because a setting may be called like a page.
            assertSame(nav().tab(page), onFx(() -> guide.spot("Einstellungen > " + page.title()).node()), page.title());
            for (SettingsSheet sheet : page.sheets()) {
                for (SettingsSection card : sheet.sections()) {
                    for (SettingsSection.Entry entry : onFx(card::entries)) {
                        String way = page.title() + (page.sheets().size() > 1 ? " > " + sheet.title() : "") + " > " + card.title() + " > " + entry.name();
                        assertFalse(entry.name().isBlank(), way);
                        GuidedWindow.Spot spot = onFx(() -> guide.spot(way));
                        assertSame(entry.node(), spot.node(), way);
                        assertTrue(spot.said().startsWith("Hervorgehoben: Einstellungen > " + way), spot.said());
                        settle();
                        assertTrue(onFx(() -> inSight(entry.node())), way + " is in sight");
                    }
                }
            }
        }
        for (String button : List.of(SettingsWindow.SAVE, SettingsWindow.CANCEL)) assertEquals(button, onFx(() -> ((Labeled) guide.spot(button).node()).getText()));
    }

    private boolean inSight(Node node) {
        Bounds window = dialog.getDialogPane().localToScene(dialog.getDialogPane().getLayoutBounds()), own = node.localToScene(node.getLayoutBounds());
        return shown(node) && node.getScene() != null && own.getHeight() > 0 && window.contains(own.getCenterX(), own.getMinY() + 1) && window.contains(own.getCenterX(), own.getMaxY() - 1);
    }

    /** A field may hold a key, a login or a folder: whatever stands in one never gets to an advisor, on no page. */
    @Test void whatIsTypedInIsNeverTold() throws Exception {
        show("");
        List<String> ways = new ArrayList<>(List.of(""));
        int fields = 0;
        for (SettingsPage page : pages()) {
            choose(page.id());
            ways.add(page.title());
            for (int sheet = 0; sheet < page.sheets().size(); sheet++) {
                select(page, sheet);
                SettingsSheet shown = page.sheets().get(sheet);
                fields += onFx(() -> {
                    dialog.getDialogPane().applyCss();
                    List<TextInputControl> found = below(shown.view(), TextInputControl.class).stream().filter(TextInputControl::isEditable)
                            .filter(field -> !inside(field, Spinner.class)).toList();
                    found.forEach(field -> field.setText("Geheim4711"));
                    below(shown.view(), ComboBox.class).stream().filter(ComboBox::isEditable).forEach(box -> box.getEditor().setText("Geheim4711"));
                    return found.size();
                });
                for (SettingsSection card : shown.sections()) for (SettingsSection.Entry entry : onFx(card::entries)) ways.add(page.title() + " > " + entry.name());
            }
        }
        assertTrue(fields > 10, "there is something to keep: " + fields);
        for (String way : ways) {
            assertFalse(read(way).contains("4711"), way);
            if (way.isEmpty()) continue;
            assertFalse(onFx(() -> guide.spot(way)).said().contains("4711"), way);
            assertFalse(onFx(() -> guide.value(way)).orElse("").contains("4711"), way);
        }
    }

    /** Whoever adds a page decides whether its values are anybody's business: these pages keep them. */
    @Test void somePagesOnlySayWhatCanBeSet() throws Exception {
        for (String page : List.of("Mein Handel", "Ton", "Anmeldung", "Sicherung")) {
            String text = read("Einstellungen > " + page);
            assertFalse(text.contains(" = "), text);
            assertTrue(text.lines().count() > 2, text);
        }
        // An access says in the program's own words how it stands, and how to get one.
        String access = read("Finnhub");
        assertTrue(access.contains("Zugänge > Nachrichten und Daten > Finnhub = "), access);
        assertTrue(access.contains("Schlüssel einfügen") && access.contains("KeePass"), access);
    }

    @Test void theOverviewIsShortAndTheWordsOfTheUserFindTheRest() throws Exception {
        String all = read("");
        for (SettingsPage page : onFx(() -> stores.pages().create())) assertTrue(all.contains("\n" + page.title() + "\n"), page.title());
        assertTrue(all.contains("Ton = Glocke") || all.contains("Ton = "), all);
        assertTrue(all.length() < 6_000, all.length() + " characters");
        assertTrue(all.endsWith("Unten: Speichern · Abbrechen"), all);
        // A whole table is told with its page.
        assertTrue(all.contains("Übliche Orders\n"), all);
        assertTrue(read("Übliche Orders").contains("Turbo, Knock-out oder Mini-Future: 9,90 €, Kauf und Verkauf 19,80 €"), read("Übliche Orders"));

        String one = read("Meldungen > Ton");
        assertTrue(one.contains("Meldungen > Alarme > Ton = "), one);
        assertTrue(one.contains("Zur Wahl: Kein Ton, "), one);
        assertTrue(one.contains("Der Schalter an der Uhr stellt alle Töne ab."), one);
        // Not by its name but by what is said about it.
        assertTrue(read("Kerzenmuster").contains("Muster > "), read("Kerzenmuster"));
        assertTrue(read("wo trage ich den Schlüssel ein").contains("Schlüssel"));
        assertTrue(read("Quastenflosser").startsWith("In den Einstellungen passt nichts zu „Quastenflosser“. Die Seiten sind: Allgemein, "));
    }

    @Test void whatIsNotThereIsSaidWithWhatThereIs() throws Exception {
        assertTrue(refused("Quastenflosser", null).contains("finde ich „Quastenflosser“ nicht"));
        String wrong = refused("Meldungen > Ton", "Nebelhorn");
        assertTrue(wrong.startsWith("„Ton“ kennt „Nebelhorn“ nicht. Zur Wahl: Kein Ton, "), wrong);
        onFx(() -> {
            guide.check("Meldungen > Ton", "Harfe");
            guide.check("Speichern", null);
            return null;
        });
        assertEquals(Optional.empty(), onFx(() -> guide.value("Quastenflosser")));
    }

    @Test void itStandsBesideTheDeskAndLeavesTheTalkFree() throws Exception {
        Bounds talk = new BoundingBox(desk.getX() + 1050, desk.getY() + 60, 330, 500);
        onFx(() -> {
            guide.open("Meldungen > Ton", talk);
            dialog = window.open().orElseThrow().dialog;
            return null;
        });
        settle();
        assertTrue(guide.showing());
        assertEquals(Modality.NONE, onFx(() -> dialog.getModality()), "the user can go on working and talking");
        assertTrue(stage().getX() + stage().getWidth() <= talk.getMinX(), stage().getX() + " + " + stage().getWidth());
        assertEquals("notices", onFx(() -> nav().chosen().id()));

        // Something else on another page: the same window turns to it.
        Stage before = stage();
        show("Zugänge > Finnhub");
        assertSame(before, stage());
        assertEquals("access", onFx(() -> nav().chosen().id()));
        // The user opens the settings meanwhile: the same window again, and from now on it is theirs.
        onFx(() -> {
            window.show(desk, "chart");
            return null;
        });
        assertSame(before, stage());
        assertEquals("chart", onFx(() -> nav().chosen().id()));
        onFx(() -> {
            guide.leave();
            return null;
        });
        assertTrue(guide.showing());
    }

    @Test void onlyWhatNobodyTookUpClosesByItself() throws Exception {
        show("Ton");
        onFx(() -> {
            guide.leave();
            return null;
        });
        settle();
        assertFalse(guide.showing(), "nobody touched it");

        // Looked around in: it stays when something else is shown, but an advisor may still close it.
        show("Ton");
        press(nav());
        onFx(() -> {
            guide.leave();
            return null;
        });
        assertTrue(guide.showing());
        assertTrue(onFx(() -> guide.close()));
        settle();
        assertFalse(guide.showing());

        // Worked on: only the user closes it.
        show("Meldungen > Ton");
        press(control("notice-sound"));
        assertFalse(onFx(() -> guide.close()));
        assertTrue(guide.showing());
        onFx(() -> {
            button("Abbrechen").fire();
            return null;
        });
        settle();
        assertFalse(guide.showing());
    }

    /** What changed on the desk while the settings stood beside it is not brought back to what it was. */
    @Test void onlyThePagesTheUserWorkedOnAreStored() throws Exception {
        show("Meldungen > Ton");
        choose("general");
        press(control("search-field-grows"));
        boolean grew = onFx(() -> {
            CheckBox grows = control("search-field-grows");
            grows.setSelected(!grows.isSelected());
            // Meanwhile somewhere else in the program:
            NoticeSettings.get().change(choice -> choice.withSound("harfe"));
            return !grows.isSelected();
        });
        onFx(() -> {
            button("Speichern").fire();
            return null;
        });
        settle();
        assertFalse(guide.showing());
        assertEquals("harfe", NoticeSettings.get().current().sound(), "the page nobody worked on stored nothing");
        show("Allgemein");
        assertEquals(!grew, onFx(() -> ((CheckBox) control("search-field-grows")).isSelected()), "the other one did");
    }

    /** In the middle of it: at its edges a press takes hold of the window itself. */
    private void press(Node node) throws Exception {
        onFx(() -> {
            Bounds at = node.localToScene(node.getLayoutBounds()), on = node.localToScreen(node.getLayoutBounds());
            Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_PRESSED, at.getCenterX(), at.getCenterY(), on.getCenterX(), on.getCenterY(),
                    MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, false, false, false, null));
            return null;
        });
        settle();
    }
}
