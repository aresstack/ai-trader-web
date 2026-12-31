package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import demo.ui.fx.DemoDesk;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The alarms as an advisor handles them in the running program: called like a model calls them, seen like the user sees them. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AlertToolsTest {
    @TempDir static Path home;
    private static DemoDesk program;

    @BeforeAll static void open() throws Exception {
        program = DemoDesk.open(home);
    }

    @AfterAll static void close() throws Exception {
        if (program != null) program.close();
    }

    @BeforeEach void nothingIsSet() throws Exception {
        desk().all().stream().map(Alert::id).forEach(desk()::remove);
        await("no card speaks of what is gone", () -> cards().stream().noneMatch(card -> card.contains("schlägt einen Alarm vor") || card.startsWith("Alarm gesetzt")));
    }

    private static AlertDesk desk() {
        return program.services().find(AlertDesk.class).orElseThrow();
    }

    /** What the tool answers to these arguments, given as name, value, name, value. */
    private static String call(String tool, Object... arguments) throws Exception {
        Map<String, Object> given = new HashMap<>();
        for (int i = 0; i < arguments.length; i += 2) given.put((String) arguments[i], arguments[i + 1]);
        return program.call(tool, given);
    }

    private static String refused(String tool, Object... arguments) {
        return assertThrows(IllegalArgumentException.class, () -> call(tool, arguments)).getMessage();
    }

    private static Alert only() {
        List<Alert> all = desk().all();
        assertEquals(1, all.size(), () -> all.stream().map(Alert::line).toList().toString());
        return all.getFirst();
    }

    private static String id(String answer) {
        Matcher id = Pattern.compile("\\[([^\\]]+)\\]").matcher(answer);
        assertTrue(id.find(), answer);
        return id.group(1);
    }

    private static BigDecimal part(Instrument instrument, String share) {
        return program.price(instrument).multiply(new BigDecimal(share)).setScale(2, RoundingMode.HALF_UP);
    }

    private static List<String> cards() throws Exception {
        return onFx(() -> program.stage().getScene().getRoot().lookupAll(".notice-card").stream()
                .map(card -> String.join(" | ", card.lookupAll(".label").stream().filter(Labeled.class::isInstance).map(label -> ((Labeled) label).getText())
                        .filter(Objects::nonNull).map(text -> text.replace('\u00a0', ' ')).toList())).toList());
    }

    /** Presses a button on the card that says this. */
    private static void press(String card, String button) throws Exception {
        await("a card says: " + card, () -> cards().stream().anyMatch(words -> words.contains(card)));
        onFx(() -> {
            Node on = program.stage().getScene().getRoot().lookupAll(".notice-card").stream()
                    .filter(one -> one.lookupAll(".label").stream().anyMatch(label -> label instanceof Labeled words && words.getText() != null && words.getText().contains(card)))
                    .findFirst().orElseThrow();
            on.lookupAll(".notice-action").stream().filter(node -> node instanceof ButtonBase action && button.equals(action.getText()))
                    .map(ButtonBase.class::cast).findFirst().orElseThrow().fire();
            return null;
        });
    }

    @Test void whatTheUserAsksForIsSetAtOnce() throws Exception {
        Instrument share = program.instrument("DEMO-T1");
        BigDecimal mark = part(share, "0.95");
        String answer = call("alarm_create", "instrument", share.name(), "price", mark, "asked", true, "note", "Dann nachkaufen.");
        Alert alert = only();
        assertEquals(id(answer), alert.id());
        assertEquals(PriceCondition.Side.BELOW, ((PriceCondition) alert.condition()).side(), "the price is above it, so it has to fall");
        assertTrue(alert.on() && !alert.proposed() && alert.own(), "it is the user's own alarm");
        assertEquals("Dann nachkaufen.", alert.note());
        assertTrue(answer.startsWith("Der Alarm ist gesetzt: [" + alert.id() + "] " + share.name() + " unter " + AlertText.price(mark, "EUR") + " · wird beobachtet, noch 5"), answer);
        assertTrue(answer.contains("Kurs " + AlertText.price(program.price(share), "EUR")), answer);
        assertTrue(call("alarm_create", "instrument", share.id(), "price", mark, "asked", "true").startsWith("Diesen Alarm gibt es schon: [" + alert.id()), "said twice, set once");
        assertEquals(alert.id(), only().id());
        press("Alarm gesetzt", "Rückgängig");
        await("it is taken back", () -> desk().all().isEmpty());
    }

    @Test void whatAnAdvisorThinksOfCountsOnceTheUserHasAgreed() throws Exception {
        String answer = call("alarm_create", "price", part(program.instrument("DEMO-A"), "0.9"), "note", "Dort lag das letzte Tief.");
        Alert proposal = only();
        assertTrue(answer.startsWith("Vorgeschlagen, noch nicht gesetzt: [" + proposal.id() + "] Demo Industrie AG unter "), answer);
        assertTrue(proposal.proposed(), "for the security in front of the user, and only as a proposal");
        assertEquals("Berater", proposal.by());
        await("the user is asked", () -> cards().stream().anyMatch(card -> card.contains("Berater schlägt einen Alarm vor") && card.contains("Dort lag das letzte Tief.")));
        assertTrue(refused("alarm_change", "id", proposal.id(), "on", true).contains("entscheidet der Nutzer"));
        assertTrue(only().proposed());

        // The advisor thinks better of it: that is another proposal.
        String other = call("alarm_change", "id", proposal.id(), "price", part(program.instrument("DEMO-A"), "0.88"));
        assertTrue(other.startsWith("Vorgeschlagen, noch nicht gesetzt: "), other);
        assertTrue(only().proposed());
        assertEquals("Dort lag das letzte Tief.", only().note());

        // "Ja, mach das."
        assertTrue(call("alarm_change", "id", only().id(), "on", true, "asked", true).startsWith("Der Vorschlag gilt jetzt: "));
        assertTrue(only().on() && !only().proposed());
        await("nobody asks any more", () -> cards().stream().noneMatch(card -> card.contains("schlägt einen Alarm vor")));

        // One that is not wanted any more goes without a word.
        String third = call("alarm_create", "waits_for", "change", "settings", "percent=4; direction=down");
        assertTrue(call("alarm_delete", "id", id(third)).startsWith("Zurückgezogen: Demo Industrie AG −4 % heute"));
        assertFalse(only().proposed());
    }

    @Test void theSameAskedForAfterItWasProposedIsTheAnswerToTheProposal() throws Exception {
        BigDecimal mark = part(program.instrument("DEMO-A"), "0.9");
        call("alarm_create", "price", mark);
        String proposed = only().id();
        assertTrue(call("alarm_create", "price", mark, "asked", true).startsWith("Der Alarm ist gesetzt: [" + proposed));
        assertFalse(only().proposed());
    }

    @Test void theUsersAlarmsAreTouchedOnlyWhenTheyAskForIt() throws Exception {
        Instrument share = program.instrument("DEMO-A");
        call("alarm_create", "price", part(share, "0.9"), "asked", true, "note", "Dann nachkaufen.");
        Alert alert = only();
        assertTrue(refused("alarm_change", "id", alert.id(), "price", part(share, "0.8")).contains("kein Vorschlag von dir"));
        assertTrue(refused("alarm_delete", "id", alert.id()).contains("kein Vorschlag von dir"));
        assertEquals(alert.text(), only().text());

        // Moved over the price it waits for the other direction, and the card takes it back.
        String answer = call("alarm_change", "id", "[" + alert.id() + "]", "price", part(share, "1.1"), "asked", true);
        assertTrue(answer.startsWith("Geändert: [" + alert.id() + "] Demo Industrie AG über ") && answer.contains("Vorher: " + alert.text()), answer);
        assertEquals("Dann nachkaufen.", only().note());
        press("Alarm geändert", "Rückgängig");
        await("it is as it was", () -> only().text().equals(alert.text()));

        call("alarm_change", "id", alert.id(), "note", "-", "every_time", true, "until", "2026-03-31", "asked", true);
        assertEquals("", only().note());
        assertTrue(only().repeating());
        assertEquals("31.03.2026", AlertWords.until(only(), java.time.ZoneId.systemDefault()));
        call("alarm_change", "id", alert.id(), "until", "ohne Ende", "asked", true);
        assertEquals(null, only().until());
        assertTrue(call("alarm_change", "id", alert.id(), "on", false, "asked", true).startsWith("Ausgeschaltet: "));
        assertEquals(AlertView.State.OFF, desk().view(alert.id()).orElseThrow().state());
        assertTrue(call("alarm_change", "id", "Demo Industrie", "on", true, "asked", true).startsWith("Eingeschaltet: "), "there is only one on this share");

        assertTrue(call("alarm_delete", "id", alert.id(), "asked", true).startsWith("Gelöscht: Demo Industrie AG unter "));
        assertTrue(desk().all().isEmpty());
        press("Alarm gelöscht", "Rückgängig");
        await("it is there again", () -> desk().find(alert.id()).isPresent());
    }

    @Test void remindersNewsAndIndicators() throws Exception {
        String reminder = call("alarm_create", "waits_for", "time", "settings", "when=in 20 Minuten; title=EZB: Zinsentscheid", "asked", true);
        assertTrue(reminder.contains(" Uhr: EZB: Zinsentscheid · wird beobachtet, in 20 Min."), reminder);
        assertEquals("", only().name(), "it is about no security, whatever the user looks at");
        String news = call("alarm_create", "waits_for", "news", "settings", "Gewinnwarnung", "asked", true);
        assertTrue(news.contains("Nachricht mit „Gewinnwarnung“") && news.contains("meldet jedes Mal"), news);
        String average = call("alarm_create", "waits_for", "average", "settings", "average=SMA 50; side=unter", "asked", true, "until", "diese Woche");
        assertTrue(average.contains("Demo Industrie AG unter SMA 50 im Tageschart · wird beobachtet, ") && average.contains("bis 08.03.2026"), average);
        assertTrue(refused("alarm_create", "waits_for", "average", "settings", "average=SMA 200; bars=5m").contains("nur im Tageschart"));

        String list = call("alarm_list");
        assertTrue(list.startsWith("Alarme: 3 beobachtet."), list);
        assertEquals(4, list.lines().count(), list);
        assertEquals(2, call("alarm_list", "instrument", "DEMO-A").lines().count(), "only one is about this share");
    }

    /** "Sag Bescheid, wenn einer meiner Werte heute 5 % fällt." */
    @Test void oneForAWholeListIsSetToldAndChangedAsOne() throws Exception {
        await("the lists are read", () -> desk().lists().all().stream().anyMatch(list -> list.name().equals("Demo-Werte") && list.size() > 5));
        int size = desk().lists().all().stream().filter(list -> list.name().equals("Demo-Werte")).findFirst().orElseThrow().size();
        String kinds = call("alarm_kinds");
        assertTrue(kinds.contains("Für jeden Wert einer Liste (list) geht alles außer price, ") && kinds.contains("Demo-Werte (" + size + " Werte)"), kinds);

        String answer = call("alarm_create", "list", "demo-werte", "asked", true);
        Alert whole = only();
        assertTrue(answer.startsWith("Der Alarm ist gesetzt: [" + whole.id() + "] Jeder in „Demo-Werte“ −5 % heute · wird beobachtet · gilt für " + size + " Werte, am nächsten dran: "
                + "Demo Chemie AG noch "), answer);
        assertTrue(answer.contains("und " + (size - 5) + " weitere Werte · meldet jedes Mal"), answer);
        assertTrue(call("alarm_create", "list", "Demo-Werte", "settings", "percent=5", "asked", true).startsWith("Diesen Alarm gibt es schon: [" + whole.id()));

        // It is one on each of these shares as well, and there is no other one on them.
        String about = call("alarm_list", "instrument", "DEMO-C");
        assertTrue(about.startsWith("Alarme zu Demo Chemie AG: 1 beobachtet.") && about.contains("Jeder in „Demo-Werte“"), about);

        String changed = call("alarm_change", "id", whole.id(), "settings", "percent=8", "note", "Dann nachsehen, warum.", "asked", true);
        assertTrue(changed.startsWith("Geändert: [" + whole.id() + "] Jeder in „Demo-Werte“ −8 % heute") && changed.contains("Vorher: −5 % heute."), changed);
        assertEquals("Dann nachsehen, warum.", only().note());

        assertTrue(refused("alarm_create", "list", "Mondwerte").contains("Es gibt: Mein Depot ("), refused("alarm_create", "list", "Mondwerte"));
        assertTrue(refused("alarm_create", "list", "Demo-Werte", "instrument", "DEMO-A").contains("Entweder instrument oder list"));
        assertTrue(refused("alarm_create", "list", "Demo-Werte", "waits_for", "price", "price", 100).contains("nur für ein einzelnes Wertpapier"));
        assertEquals(whole.id(), only().id(), "nothing of that was set");

        assertTrue(call("alarm_delete", "id", whole.id(), "asked", true).startsWith("Gelöscht: Jeder in „Demo-Werte“ −8 % heute"));
        assertTrue(desk().all().isEmpty() && desk().views().isEmpty(), "with it goes what belongs to it");
    }

    @Test void whatDoesNotFitIsSaidSoThatItCanBePutRight() throws Exception {
        assertTrue(refused("alarm_create", "instrument", "Mondfahrt AG", "price", 100).contains("Dazu finde ich kein Wertpapier"));
        assertTrue(refused("alarm_create", "waits_for", "entry").contains("nichts im Depot"));
        assertTrue(refused("alarm_create", "waits_for", "Vollmond").contains("Es gibt: price (Kurs), change (Veränderung)"));
        assertTrue(refused("alarm_create", "waits_for", "change", "price", 100).contains("keine Angabe „price“"));
        assertTrue(refused("alarm_create").contains("Kurs"), "nobody can guess the price");
        assertTrue(refused("alarm_create", "price", 90, "until", "2026-02-01").contains("schon vorbei"));
        assertTrue(refused("alarm_change", "id", "nope", "on", true, "asked", true).contains("alarm_list"));
        assertTrue(desk().all().isEmpty(), "nothing of that was set");

        // A US share in dollars, and one that is meant in the wrong currency or with a slip of the comma.
        String dollars = call("alarm_create", "instrument", "DEMO-US", "price", 100, "venue", "USD", "asked", true);
        assertTrue(dollars.contains("Demo US Corp unter 100,00 $"), dollars);
        assertTrue(refused("alarm_create", "instrument", "DEMO-US", "price", 100, "venue", "Mond").contains("Es gibt: "));
        assertTrue(call("alarm_create", "instrument", "DEMO-T1", "price", 1.5, "asked", true).contains("Das ist weit weg vom Kurs."));
        assertTrue(call("alarm_create", "price", part(program.instrument("DEMO-A"), "1.1"), "side", "below", "asked", true).contains("Der Kurs steht schon darunter."));
        String kinds = call("alarm_kinds", "instrument", "DEMO-T1");
        assertTrue(kinds.contains("change: Veränderung. percent (%, Vorgabe 5)") && kinds.contains("geht gerade nicht: entry (nichts im Depot)"), kinds);
        assertTrue(call("alarm_kinds", "waits_for", "signal").contains("macd/up (MACD steigt über seine Signallinie)"));
    }

    /** What the user says opens the topic, so that the advisor has these tools at hand without looking for them. */
    @Test void theWordsOfTheUserBringTheTools() {
        for (String said : List.of("Sag Bescheid, wenn SAP unter 200 fällt.", "Erinner mich um halb vier an die EZB.", "Welche Alarme habe ich?", "Kannst du den Kurs im Auge behalten?")) {
            assertTrue(program.application().toolbox().topics().stream().filter(topic -> topic.id().equals("alarm")).findFirst().orElseThrow().meant(said) > 0, said);
        }
    }
}
