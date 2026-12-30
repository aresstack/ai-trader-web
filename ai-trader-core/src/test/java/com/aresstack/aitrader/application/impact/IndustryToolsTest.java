package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCountries;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndustryToolsTest {
    private static final CountryIndustries WORLD = CountryIndustries.bundled(Companies.bundled(Industries.bundled()), new StockSectors());

    private static String ask(Map<String, Object> arguments) {
        DeskToolbox toolbox = new DeskToolbox();
        IndustryTools.register(toolbox, () -> WORLD, WorldCountries.bundled(HeadlinePlaces.bundled()));
        try {
            return ((DeskToolResult.Text) toolbox.find("world_industries").orElseThrow().handler().call(arguments)).text();
        } catch (Exception failed) {
            throw new AssertionError(failed);
        }
    }

    private static void holds(String text, String... parts) {
        for (String part : parts) assertTrue(text.contains(part), part + " is missing in:\n" + text);
    }

    @Test
    void aCountryTellsWhatItIsKnownFor() {
        String germany = ask(Map.of("place", "Deutschland"));
        holds(germany, "Branchen in Deutschland", "DAX, MDAX, SDAX und TecDAX", "Börsenwerte stecken nicht darin",
                "bekannt: Autos (", "im Durchschnitt aller Länder", "Größte Firmen: SAP (Software)");
        assertFalse(germany.contains("DE000"), "ISINs only when an industry is asked for");
    }

    @Test
    void anIndustryTellsWhereItIsStrong() {
        String chips = ask(Map.of("industry", "Halbleiter"));
        holds(chips, "Wo Halbleiter zu Hause ist · ganze Welt", "1. Taiwan ", "TSMC", "Südkorea", "USA");
        String europe = ask(Map.of("industry", "Autos", "place", "Europa"));
        holds(europe, "Deutschland", "Volkswagen");
        assertFalse(europe.contains("Toyota"));
    }

    @Test
    void bothTogetherNameTheCompanies() {
        String text = ask(Map.of("industry", "Autos", "place", "DE"));
        holds(text, "Autos in Deutschland", "- Volkswagen (Autohersteller) [DE0007664039]", "world_impact mit stock");
        holds(ask(Map.of("industry", "Autos", "place", "Norwegen")), "ist keine aus dieser Branche");
    }

    @Test
    void whatNobodyKnowsIsSaid() {
        holds(ask(Map.of("place", "Atlantis")), "kenne ich nicht");
        holds(ask(Map.of("industry", "Frei erfundenes Gewerbe")), "kenne ich nicht", "Autos", "Versicherungen");
        holds(ask(Map.of("place", "Iran")), "keine Firmenliste");
    }

    @Test
    void withoutAQuestionEveryCountrySaysWhatItIsKnownFor() {
        String all = ask(Map.of());
        holds(all, "Deutschland: Autos", "Norwegen: Öl und Gas", "Taiwan: ");
        assertFalse(all.contains("Ungarn"), "nothing stands out there");
    }
}
