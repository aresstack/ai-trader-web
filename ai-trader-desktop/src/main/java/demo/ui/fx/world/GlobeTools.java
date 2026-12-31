package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.IndustryChoice;
import com.aresstack.aitrader.application.impact.IndustryGroups;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.world.WorldCase;
import demo.ui.fx.present.Stagehand;
import javafx.application.Platform;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * The tool with which an advisor moves the globe as the user does with the mouse: turn it to a place, go nearer, mark it or
 * click it, colour the countries by something else, choose an industry or an event. It opens the window when it is not there,
 * waits until the globe has arrived, and says what is to be seen then.
 */
final class GlobeTools {
    /** So long the reading of the events and of the countries' companies may take when the window has just been opened. */
    private static final long READING = 9_000, ARRIVING = 2_500, STEP = 60;

    private final WorldDesk desk;

    private GlobeTools(WorldDesk desk) {
        this.desk = desk;
    }

    static void register(DeskToolbox toolbox, WorldDesk desk) {
        GlobeTools tools = new GlobeTools(desk);
        toolbox.topic(ToolTopic.of("world", "the globe: turn it, mark or click countries, colour it by prices, dates or industries",
                "Die Weltkugel bedienst du mit world_show, so wie der Nutzer mit der Maus: Land, Region oder Seeweg (place) hervorheben oder mit choose anklicken, "
                        + "näher heran (zoom), Karte (map), Branche (industry) und Vorgang (event) wählen. Mit share ziehst du Bögen vom Sitz einer Aktie zu den Ländern, "
                        + "in denen sie verkauft und einkauft, und stellst die Vorgänge daneben, die sie treffen. Das Fenster öffnet sich dabei von selbst. "
                        + "Zeig auf der Kugel, wovon du sprichst, sobald es um Länder, Seewege oder Branchen geht, einen Ort nach dem anderen, und sag dazu, was dort zu sehen ist. "
                        + "Hervorheben genügt zum Erklären; klick nur an, wenn der Nutzer sich auf den Ort beschränken will.",
                "weltkugel", "globus", "kugel", "weltkarte", "landkarte", "zeig mir auf", "seeweg", "straße von", "suez", "panamakanal", "hormus",
                "umsatzländer", "lieferländer", "wo verkauft"));
        toolbox.register(new DeskTool("world_show",
                "Show something on the globe of the Weltlage window, the way the user would do it with the mouse; the window opens by itself. Turns to a place "
                        + "and marks it, goes nearer or shows the whole globe, clicks a country, colours the countries by events, index prices, dates or industries, "
                        + "and chooses an industry or an event. Whatever is left out stays as it is. Returns in words what is to be seen then, with everything "
                        + "the card of the country says.",
                List.of(text("place", "Country (German name or ISO code; every country of the world), part of the world (Europa, Südostasien, Nahost, Euroraum …) or "
                                + "sea route (Straße von Hormus, Suezkanal, Taiwanstraße …). Several countries separated by commas are marked together. Welt "
                                + "for the whole globe."),
                        new DeskTool.Parameter("choose", "true clicks the place: the events beside the globe and the linked windows are narrowed to it; "
                                + "with place Welt to nothing. Leave it out to only turn there and mark it.", DeskTool.Kind.FLAG, false),
                        text("zoom", "nah: so near that the place fills the globe; ganz: the whole globe; näher or weiter: one step."),
                        text("map", "What the countries are coloured by: Vorgänge (running events), Kurse (move of the lead index), Termine (coming dates) "
                                + "or Branchen (what a country is known for)."),
                        text("industry", "Industry whose home countries the globe colours, e.g. Autos, Halbleiter, Pharma; alle takes the choice away."),
                        text("event", "A running event, by id or in words as world_cases names it: its countries are coloured and its page opens beside the globe."),
                        text("share", "A share by name or ISIN: arcs lead from its home to the countries it sells to and buys from, and only the events that reach it "
                                + "stand beside the globe; alle takes that away.")),
                arguments -> DeskToolResult.text(tools.show(ToolArguments.of(arguments)))));
    }

    private static DeskTool.Parameter text(String name, String description) {
        return new DeskTool.Parameter(name, description, DeskTool.Kind.TEXT, false);
    }

    private String show(ToolArguments given) {
        GlobeWish wish = wish(given);
        Stagehand.get().open(PanelKind.WORLD, null);
        WorldPanel window = onFx(desk::window).orElseThrow(() -> new IllegalStateException("Das Fenster Weltlage ist gerade nicht zu sehen."));
        await(READING, () -> window.ready(wish));
        if (wish.industries() && !onFx(() -> window.ready(wish))) throw new IllegalStateException("Die Branchen der Länder werden noch gelesen. Versuch es gleich noch einmal.");
        onFx(() -> {
            window.show(wish);
            return null;
        });
        await(ARRIVING, window::settled);
        return onFx(window::told);
    }

    // ── What is wanted ──────────────────────────────────────────

    private GlobeWish wish(ToolArguments given) {
        String words = given.text("place");
        WorldCountries.Place place = words.isEmpty() ? null : new GlobePlaces(WorldShapes.load(), desk.impact().cases().countries()).find(words)
                .orElseThrow(() -> new IllegalArgumentException("Den Ort „" + words + "“ kenne ich nicht. Nenne ein Land (Name oder ISO-Code), einen Teil der Welt, "
                        + "z. B. Südostasien oder Nahost, oder einen Seeweg, z. B. Suezkanal; mehrere Länder durch Kommas getrennt."));
        String trade = given.text("industry");
        boolean every = trade.equalsIgnoreCase("alle") || trade.equalsIgnoreCase("keine");
        Optional<IndustryChoice> industry = every ? Optional.empty() : IndustryGroups.bundled().named(trade);
        if (!trade.isEmpty() && !every && industry.isEmpty()) {
            throw new IllegalArgumentException("Die Branche „" + trade + "“ kenne ich nicht. Es gibt: " + String.join(", ", IndustryGroups.bundled().labels()) + ".");
        }
        String named = given.text("share");
        return new GlobeWish(place, given.flag("choose"), zoom(given.text("zoom")), map(given.text("map")), !trade.isEmpty(), industry.orElse(null),
                event(given.text("event")), !named.isEmpty(), share(named));
    }

    private Company share(String words) {
        if (words.isEmpty() || words.equalsIgnoreCase("alle") || words.equalsIgnoreCase("keine")) return null;
        return desk.impact().company(words).orElseThrow(() ->
                new IllegalArgumentException("Die Aktie „" + words + "“ kenne ich nicht. Nenne ihren Namen oder ihre ISIN, bei einem Schein die Aktie dahinter."));
    }

    private static GlobeWish.Zoom zoom(String words) {
        return switch (words.toLowerCase(Locale.ROOT)) {
            case "" -> null;
            case "nah", "nahe", "heran", "groß", "near", "close" -> GlobeWish.Zoom.NEAR;
            case "ganz", "alles", "whole" -> GlobeWish.Zoom.WHOLE;
            case "näher", "naeher", "closer", "nearer", "in" -> GlobeWish.Zoom.IN;
            case "weiter", "weiter weg", "farther", "out" -> GlobeWish.Zoom.OUT;
            default -> throw new IllegalArgumentException("zoom kennt „" + words + "“ nicht. Es gibt: nah, ganz, näher, weiter.");
        };
    }

    private static GlobePane.Mode map(String words) {
        if (words.isEmpty()) return null;
        return Arrays.stream(GlobePane.Mode.values()).filter(mode -> mode.label().equalsIgnoreCase(words) || mode.name().equalsIgnoreCase(words)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("map kennt „" + words + "“ nicht. Es gibt: "
                        + Arrays.stream(GlobePane.Mode.values()).map(GlobePane.Mode::label).collect(Collectors.joining(", ")) + "."));
    }

    private String event(String words) {
        if (words.isEmpty()) return null;
        return desk.impact().cases().find(words).map(WorldCase::id).orElseThrow(() ->
                new IllegalArgumentException("Einen Vorgang „" + words + "“ gibt es gerade nicht. world_cases nennt die laufenden."));
    }

    // ── Waiting ─────────────────────────────────────────────────

    /** Looks on the interface thread, again and again, until it is so or the time is up. */
    private static void await(long atMost, BooleanSupplier so) {
        long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(atMost);
        while (!onFx(so::getAsBoolean) && System.nanoTime() < until) {
            try {
                Thread.sleep(STEP);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static <T> T onFx(Callable<T> task) {
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                result.complete(task.call());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        try {
            return result.get(Stagehand.PATIENCE, TimeUnit.SECONDS);
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof RuntimeException said) throw said;
            throw new IllegalStateException(failure.getCause());
        } catch (TimeoutException slow) {
            throw new IllegalStateException("Die Oberfläche antwortet gerade nicht.");
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("abgebrochen");
        }
    }
}
