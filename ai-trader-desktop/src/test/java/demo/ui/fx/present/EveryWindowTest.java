package demo.ui.fx.present;

import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.DemoDesk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every window of the program as an advisor finds it: something is to be read there, and whatever can be set or pressed
 * and every table has a name the user would understand and the advisor finds it by. A new window is part of this by
 * itself, and so are new tools: somebody has to say what they are for.
 *
 * <p>What to do where something is missing stands in the message; more in {@code docs/architecture/berater-praesentation.md}
 * and {@code desk-tools.md}.</p>
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class EveryWindowTest {
    /** So many characters of an answer the models inside the program take. */
    private static final int MOST_TEXT = 12_000;
    /** So many windows are open at a time: each fetches what it shows while the others open. */
    private static final int AT_A_TIME = 6;
    private static final Pattern ADDRESS = Pattern.compile("(?i).*\\b[a-z]+://.*|.*\\bwww\\..*");
    private static final String NAME_IT = "; give it a tooltip, a label before it, an accessible text (a table) or AdvisorMay.name (a group of buttons)";

    @TempDir
    Path home;

    @Test
    void whateverTheProgramOffersAnAdvisorCanFindAndName() throws Exception {
        List<String> missing = new ArrayList<>();
        try (DemoDesk desk = DemoDesk.open(home)) {
            for (String topic : desk.application().toolbox().undescribed()) {
                missing.add("Tools " + topic + "_…: nobody says what they are for; toolbox.topic(ToolTopic.of(\"" + topic + "\", …)) beside them");
            }
            Stagehand hand = Stagehand.get();
            List<PanelKind> kinds = Arrays.stream(PanelKind.values()).filter(PanelKind::inMenu).filter(kind -> hand.offers(kind.id())).toList();
            assertTrue(kinds.size() > 30, kinds.toString());
            for (int from = 0; from < kinds.size(); from += AT_A_TIME) {
                Map<PanelKind, String> open = new LinkedHashMap<>();
                for (PanelKind kind : kinds.subList(from, Math.min(kinds.size(), from + AT_A_TIME))) {
                    open.put(kind, hand.open(kind.id(), kind.instrumentBound() ? "Demo Technologie AG" : null));
                }
                for (Map.Entry<PanelKind, String> window : open.entrySet()) {
                    // Two entries can lead to one window, each to a tab of its own.
                    if (Collections.frequency(open.values(), window.getValue()) > 1) hand.open(window.getKey().id(), "Demo Technologie AG");
                    look(hand, window.getKey(), window.getValue(), missing);
                }
                for (String id : Set.copyOf(open.values())) hand.close(id);
            }
        }
        assertEquals("", String.join("\n", missing));
    }

    private static void look(Stagehand hand, PanelKind kind, String id, List<String> missing) throws Exception {
        String window = "Window " + kind.label() + ": ";
        String text = hand.read(id, 12, 1, "");
        if (text.contains("nichts Lesbares")) missing.add(window + "there is nothing to read; say what it paints with a Presentable");
        if (text.length() > MOST_TEXT) missing.add(window + "its text has " + text.length() + " characters, a model gets only " + MOST_TEXT);
        DemoDesk.onFx(() -> {
            PanelReader reader = hand.look(id).reader();
            names(window + "the setting ", reader.settings(), Setting::name, setting -> setting.node().getId(), reader::settingNamed, missing);
            names(window + "the button ", reader.presses(), Press::name, press -> press.node().getId(), reader::pressNamed, missing);
            names(window + "the table ", reader.grids(), Grid::name, Grid::id, reader::grid, missing);
            return null;
        });
    }

    private static <T> void names(String what, List<T> things, Function<T, String> name, Function<T, String> id, Function<String, Optional<T>> find,
                                  List<String> missing) {
        for (T thing : things) {
            String said = name.apply(thing), known = id.apply(thing) == null ? "" : id.apply(thing), plain = said.replaceFirst(" \\d+$", "");
            String line = what + "\"" + said + "\"" + (known.isEmpty() ? "" : " (id " + known + ")");
            if (said.codePoints().filter(Character::isLetter).count() < 2) missing.add(line + " has no name" + NAME_IT);
            else if (!known.isEmpty() && (plain.equals(known) || plain.equalsIgnoreCase(known.replace('-', ' ').replace('_', ' ')))) missing.add(line + " has only its id for a name" + NAME_IT);
            else if (ADDRESS.matcher(said).matches()) missing.add(line + " is called by an address" + NAME_IT);
            else if (find.apply(said).filter(found -> found == thing).isEmpty()) missing.add(line + " is not the one found by this name");
        }
    }
}
