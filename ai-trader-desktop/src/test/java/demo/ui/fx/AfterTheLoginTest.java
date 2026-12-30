package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.present.Stagehand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Whoever opens a window before the login finds it filled after the login, without opening it again or pressing
 * anything: it says as much as the same window opened later. A new kind of window is checked as soon as it exists.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AfterTheLoginTest {
    /** Windows that show nothing of the bank's, so the login changes nothing for them. */
    private static final Set<PanelKind> WITHOUT_THE_BANK = EnumSet.of(PanelKind.ASSISTANT, PanelKind.SEARCH, PanelKind.WHITEBOARD, PanelKind.DATA_SOURCES,
            PanelKind.SCHOOL, PanelKind.LAB, PanelKind.WORLD, PanelKind.EVENT_CALENDAR, PanelKind.INSIDER_TRADES, PanelKind.NEWS);
    /** Reports that the program writes by itself in the first minutes of a day, one after the other. */
    private static final Set<PanelKind> STILL_WRITING = EnumSet.of(PanelKind.INSIGHT);
    private static final int AT_A_TIME = 4;
    /** So much of what a window says when it is opened after the login has to stand in the one that waited for it. */
    private static final double ENOUGH = 0.85;
    /** What a window says only while nobody is logged in. */
    private static final Pattern SIGNED_OUT = Pattern.compile("sobald du angemeldet|Nicht verbunden|Demo-Verbindung getrennt|" + Offline.LOGIN + " ·|· " + Offline.LOGIN + "\\b");

    @TempDir
    Path home;

    @Test
    void everyWindowFillsItselfAfterTheLogin() throws Exception {
        List<PanelKind> kinds = Arrays.stream(PanelKind.values()).filter(kind -> kind.inMenu() && !WITHOUT_THE_BANK.contains(kind) && !STILL_WRITING.contains(kind)).toList();
        Map<PanelKind, String> empty = new LinkedHashMap<>();
        for (int from = 0; from < kinds.size(); from += AT_A_TIME) {
            List<PanelKind> some = kinds.subList(from, Math.min(kinds.size(), from + AT_A_TIME));
            try (DemoDesk desk = DemoDesk.signedOut(Files.createDirectory(home.resolve("start" + from)))) {
                check(desk, some, empty);
            }
        }
        assertEquals(Map.of(), empty);
    }

    private static void check(DemoDesk desk, List<PanelKind> kinds, Map<PanelKind, String> empty) throws Exception {
        Stagehand hand = Stagehand.get();
        Instrument share = DemoCompanies.byInstrumentId("DEMO-D").orElseThrow().instrument();
        Listing venue = DemoMarket.listing(share, share.exchangeIds().getFirst());
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, share, venue));
        Map<PanelKind, String> waiting = new LinkedHashMap<>();
        for (PanelKind kind : kinds) if (hand.offers(kind.id())) waiting.put(kind, open(desk, kind, share, venue));
        for (String window : waiting.values()) atRest(hand, window);
        desk.login();
        for (Map.Entry<PanelKind, String> window : waiting.entrySet()) {
            String complaint = complaint(hand, desk, window.getKey(), window.getValue(), share, venue);
            if (!complaint.isEmpty()) empty.put(window.getKey(), complaint);
        }
    }

    /** Empty when the window that waited says as much as one opened now; it gets a while to do so. */
    private static String complaint(Stagehand hand, DemoDesk desk, PanelKind kind, String window, Instrument share, Listing venue) throws Exception {
        String other = desk.run(kind.instrumentBound() ? WorkspaceCommand.OpenInstrumentPanel.of(kind, share, venue) : WorkspaceCommand.OpenPanel.fresh(kind));
        if (!other.equals(window)) {
            String full = atRest(hand, other);
            hand.close(other);
            return compare(hand, window, full);
        }
        // There is only one of its kind: what it says now is compared with what it says when it is opened again.
        String waited = atRest(hand, window);
        hand.close(window);
        String full = atRest(hand, open(desk, kind, share, venue));
        return lacks(waited, full);
    }

    private static String compare(Stagehand hand, String window, String full) throws InterruptedException {
        long deadline = System.nanoTime() + 60_000_000_000L;
        while (true) {
            String lacks = lacks(read(hand, window), full);
            if (lacks.isEmpty() || System.nanoTime() > deadline) return lacks;
            Thread.sleep(500);
        }
    }

    private static String lacks(String now, String full) {
        boolean out = SIGNED_OUT.matcher(now).find();
        if (!out && now.length() >= full.length() * ENOUGH) return "";
        return (out ? "is still waiting for the login" : "says less than one opened now") + ":\n" + now + "\n--- opened now:\n" + full + "\n";
    }

    /** What a window says once it has stopped changing. */
    private static String atRest(Stagehand hand, String window) throws InterruptedException {
        long deadline = System.nanoTime() + 60_000_000_000L;
        List<Integer> before = new ArrayList<>();
        while (true) {
            String now = read(hand, window);
            before.add(now.length());
            int size = before.size();
            // Prices go on moving; it is the amount that counts.
            if (size > 3 && before.subList(size - 4, size).stream().allMatch(length -> Math.abs(length - now.length()) < 12) || System.nanoTime() > deadline) return now;
            Thread.sleep(400);
        }
    }

    private static String open(DemoDesk desk, PanelKind kind, Instrument share, Listing venue) throws Exception {
        return desk.run(kind.instrumentBound() ? WorkspaceCommand.OpenInstrumentPanel.of(kind, share, venue) : WorkspaceCommand.OpenPanel.of(kind));
    }

    private static String read(Stagehand hand, String window) {
        return hand.read(window, 12, 1, "");
    }
}
