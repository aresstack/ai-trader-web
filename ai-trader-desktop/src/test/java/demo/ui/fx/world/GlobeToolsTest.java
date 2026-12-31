package demo.ui.fx.world;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.world.GeoPoint;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.ui.ValueChip;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An advisor moves the globe in the whole program: with its own tool, and with those that work on every window. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GlobeToolsTest {
    static {
        // The globe needs a 3D picture to turn; without a graphics card the software renderer draws it.
        System.setProperty("prism.order", "es2,sw");
        System.setProperty("prism.forceGPU", "true");
    }

    private DemoDesk desk;

    @BeforeAll void open(@TempDir Path home) throws Exception {
        desk = DemoDesk.open(home);
    }

    @AfterAll void close() throws Exception {
        desk.close();
    }

    private String show(Map<String, Object> wish) throws Exception {
        return desk.call("world_show", wish);
    }

    private WorldPanel window() throws Exception {
        return DemoDesk.onFx(() -> (WorldPanel) desk.stage().getScene().lookup(".world-panel").getUserData());
    }

    private <T> T globe(Function<GlobeView, T> asked) throws Exception {
        WorldPanel window = window();
        return DemoDesk.onFx(() -> asked.apply(window.globe().globe()));
    }

    private String region() throws Exception {
        return DemoDesk.onFx(() -> ((ValueChip) desk.stage().getScene().lookup("#world-place")).getText());
    }

    /** Where the middle of the picture is, as latitude and longitude. */
    private void assertFaces(double latitude, double longitude) throws Exception {
        double[] turn = globe(GlobeView::turn);
        assertEquals(latitude, turn[1], 6, "latitude");
        assertEquals(0, GeoPoint.normalizeLongitude(longitude - turn[0]), 6, "longitude");
    }

    @Test void itOpensTheWindowTurnsToACountryAndReadsItsCard() throws Exception {
        String told = show(Map.of("place", "Japan", "map", "Vorgänge", "industry", "alle"));
        assertTrue(DemoDesk.onFx(() -> desk.workspace().state().panels().stream().anyMatch(panel -> panel.kind() == PanelKind.WORLD)));
        assertTrue(told.startsWith("Auf der Weltkugel: Japan. Hervorgehoben, nicht angeklickt"), told);
        assertTrue(told.contains("Leitindex: Nikkei 225"), told);
        assertEquals("JP", globe(GlobeView::selected));
        assertEquals("Region: Alle", region(), "pointing at a country does not narrow the events");
        if (globe(GlobeView::threeD)) assertFaces(37, 138);
    }

    @Test void itClicksACountryLikeTheUserAndTakesTheChoiceBack() throws Exception {
        String told = show(Map.of("place", "Frankreich", "choose", true, "map", "Vorgänge", "industry", "alle"));
        assertEquals("Region: Frankreich", region());
        assertTrue(told.contains("sind auf Frankreich eingegrenzt"), told);
        String all = show(Map.of("place", "Welt", "choose", true));
        assertEquals("Region: Alle", region());
        assertEquals("", globe(GlobeView::selected));
        assertTrue(all.startsWith("Auf der Weltkugel: die ganze Welt, kein Land gewählt."), all);
    }

    @Test void itMarksARegionAndASeaRoute() throws Exception {
        String told = show(Map.of("place", "Südostasien", "map", "Kurse", "industry", "alle"));
        assertTrue(globe(GlobeView::marked).containsAll(Set.of("ID", "VN")));
        assertTrue(told.contains("11 Länder hervorgehoben.") && told.contains("- Thailand: SET Bangkok "), told);

        told = show(Map.of("place", "Hormus"));
        assertTrue(told.startsWith("Auf der Weltkugel: Straße von Hormus."), told);
        assertTrue(globe(GlobeView::marked).contains("IR"));
        if (!globe(GlobeView::threeD)) return;
        assertEquals("Straße von Hormus", globe(GlobeView::pins).get(0).name());
        assertFaces(26.6, 56.3);

        // The next click of the user takes away what somebody has shown.
        WorldPanel window = window();
        DemoDesk.onFx(() -> {
            window.globe().globe().select("DE");
            window.country("DE");
            return null;
        });
        assertTrue(globe(GlobeView::pins).isEmpty());
        assertTrue(globe(GlobeView::marked).isEmpty());
        assertEquals("DE", globe(GlobeView::selected));
        show(Map.of("place", "Welt", "choose", true));
    }

    @Test void itShowsWhereAnIndustryIsAtHome() throws Exception {
        String told = show(Map.of("place", "Deutschland", "industry", "Autos"));
        assertEquals(GlobePane.Mode.INDUSTRIES, DemoDesk.onFx(window().globe()::mode));
        assertTrue(told.contains("Branche Autos, Anteil an den großen Firmen des Landes: "), told);
        assertTrue(told.contains("Demo Automobil AG, Autohersteller"), told);
        String event = show(Map.of("event", "Zölle auf Halbleiter", "map", "Vorgänge", "industry", "alle"));
        assertTrue(event.contains("Kräftig gefärbt: Länder des Vorgangs „US-Zölle auf Halbleiter“"), event);
    }

    @Test void itShowsWhereAShareSellsAndBuys() throws Exception {
        String told = show(Map.of("share", "Lumoptic Devices", "map", "Vorgänge"));
        assertTrue(told.contains("Es geht um Lumoptic Devices (Sitz USA). Bögen führen zu: Taiwan: Einkauf 48"), told);
        assertTrue(told.contains("China 22"), told);
        assertTrue(told.contains("Daneben stehen nur die Vorgänge, die sie treffen: "), told);
        assertEquals(List.of("TW", "CN", "TW"), globe(view -> view.arcs().shown().ways().stream().map(GlobeArcs.Way::country).toList()));
        if (globe(GlobeView::threeD)) assertTrue(globe(view -> view.arcs().drawn()) > 0);

        String all = show(Map.of("share", "alle"));
        assertFalse(all.contains("Es geht um"), all);
        assertEquals(List.of(), globe(view -> view.arcs().shown().ways()));
    }

    @Test void whatItDoesNotUnderstandItSaysWithAWayOn() {
        for (Map<String, Object> wrong : List.<Map<String, Object>>of(Map.of("place", "Atlantis"), Map.of("industry", "Zeppeline"),
                Map.of("map", "Wetter"), Map.of("zoom", "schräg"), Map.of("event", "Landung der Marsmenschen"), Map.of("share", "Zeppelinwerke Atlantis"))) {
            String said = assertThrows(IllegalArgumentException.class, () -> show(wrong)).getMessage();
            assertTrue(said.contains("Es gibt: ") || said.contains("Nenne ein Land") || said.contains("world_cases") || said.contains("Nenne ihren Namen"), said);
        }
    }

    @Test void theToolsForEveryWindowFindCountriesModesAndFiltersByName() throws Exception {
        show(Map.of("place", "Welt", "choose", true, "industry", "alle"));
        assertEquals("Karte steht jetzt auf „Kurse“.", desk.call("view_set", Map.of("panel", "world", "setting", "Karte", "value", "Kurse")));
        assertEquals("Branche steht jetzt auf „Branche: Autos“.", desk.call("view_set", Map.of("panel", "world", "setting", "Branche", "value", "Autos")));
        desk.call("view_set", Map.of("panel", "world", "setting", "Branche", "value", "Alle"));
        // A country without any sign on the map is found by its name as well, and let go again.
        assertTrue(desk.call("view_point", Map.of("panel", "world", "target", "Uruguay")).startsWith("Hervorgehoben: Uruguay"));
        assertEquals("UY", globe(GlobeView::selected));
        assertEquals("Hervorgehoben: Suezkanal", desk.call("view_point", Map.of("panel", "world", "target", "Suezkanal")));
        desk.call("view_point_end", Map.of());
        DemoDesk.await("the mark is gone", () -> globeQuiet());
    }

    private boolean globeQuiet() {
        try {
            return globe(GlobeView::pins).isEmpty() && globe(GlobeView::selected).isEmpty() && globe(GlobeView::marked).isEmpty();
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    @Test void theEuroAreaIsOneLineOfTheRegions() throws Exception {
        show(Map.of("place", "Welt", "choose", true));
        List<String> regions = DemoDesk.onFx(() -> List.copyOf(WorldFilters.texts((ValueChip) desk.stage().getScene().lookup("#world-place"))));
        assertEquals(1, regions.stream().filter(text -> text.startsWith("Euroraum")).count(), regions.toString());
        WorldCountries countries = WorldCountries.bundled(HeadlinePlaces.bundled());
        long members = regions.stream().filter(text -> HeadlinePlaces.euroMembers().stream().map(countries::name).anyMatch(text::startsWith)).count();
        assertTrue(members < 6, "members without anything of their own are left out: " + regions);
    }
}
