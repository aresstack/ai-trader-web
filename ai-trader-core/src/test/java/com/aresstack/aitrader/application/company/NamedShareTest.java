package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A company of the American lists and its share at the broker, which writes names in its own way. */
class NamedShareTest {
    private final List<Instrument> listed = new ArrayList<>();
    private final List<String> asked = new ArrayList<>();
    private final NamedShare shares = new NamedShare(new MarketOverview(words -> {
        asked.add(words);
        return listed.stream().filter(one -> Arrays.stream(words.toLowerCase(Locale.ROOT).split(" ")).allMatch(one.name().toLowerCase(Locale.ROOT)::contains)).toList();
    }, instrument -> List.of(), null, listing -> null, List::of));

    @Test void theLegalFormMakesNoDifference() {
        list("DE000SV1AB26", "ROCKET LAB CALL 26 SG", "Optionsschein");
        list("US7731211089", "ROCKET LAB USA INC. -,0001", "Aktie");
        assertEquals(Optional.of("US7731211089"), isin("Rocket Lab Corp"));
        assertEquals(List.of("Rocket Lab"), asked, "one question to the broker is enough");
        assertEquals(Optional.of("US7731211089"), isin("ROCKET LAB CORP /DE/"));
    }

    @Test void aShortenedNameIsFoundByItsFirstWord() {
        list("US74386T1051", "PROVIDENT FINL SVCS DL-,01", "Aktie");
        list("US7438681014", "PROVIDENT FINL HLDGS", "Aktie");
        assertEquals(Optional.of("US7438681014"), isin("PROVIDENT FINANCIAL HOLDINGS INC"));
        assertEquals(List.of("PROVIDENT FINANCIAL", "PROVIDENT"), asked);
        assertEquals(Optional.of("US74386T1051"), isin("PROVIDENT FINANCIAL SERVICES INC"));
    }

    @Test void aSimilarNameIsAnotherCompany() {
        assertFalse(NamedShare.same("Commerce.com, Inc.", "COMMERCE BANCSHARES DL 5", true));
        assertFalse(NamedShare.same("Tron Inc.", "KEY TRONIC CORP.", true));
        assertFalse(NamedShare.same("Peoples Bancorp Inc.", "PEOPLES BANCORP NC", true));
        assertTrue(NamedShare.same("Trip.com Group Ltd", "TRIP.COM GROUP SP.ADR 1/8", false));
        assertTrue(NamedShare.same("INTERPARFUMS INC", "INTER PARFUMS INC. DL-,001", false));
        assertTrue(NamedShare.same("Kyverna Therapeutics, Inc.", "KYVERNA THERAP. DL-,001", true));
        assertTrue(NamedShare.same("U.S. GoldMining Inc.", "US GOLDMINING INC.", false));
        assertFalse(NamedShare.same("U.S. GoldMining Inc.", "U.S. GOLD CORP. DL-,001", true));
    }

    @Test void inGermanyAnotherCompanyMayBearTheName() {
        list("DE0006599905", "MERCK KGAA O.N.", "Aktie");
        list("DE0005664809", "EVOTEC SE INH O.N.", "Aktie");
        assertEquals(Optional.empty(), isin("Merck & Co., Inc."));
        assertEquals(Optional.of("DE0005664809"), isin("Evotec SE"));
        list("US58933Y1055", "MERCK CO. DL-,01", "Aktie");
        assertEquals(Optional.of("US58933Y1055"), isin("Merck & Co., Inc."));
    }

    @Test void whatIsNotClearIsNotGuessed() {
        list("US35137L1052", "FOX CORP. A DL-,01", "Aktie");
        list("US35137L2043", "FOX CORP. B DL-,01", "Aktie");
        assertEquals(Optional.empty(), isin("Fox Corp"));
        assertEquals(Optional.empty(), isin("Nobody Knows Inc."));
        assertEquals(Optional.empty(), isin(""));
    }

    private Optional<String> isin(String name) {
        return shares.find(name).map(Instrument::isin);
    }

    /** The broker's id of a security is its ISIN. */
    private void list(String isin, String name, String type) {
        listed.add(new Instrument(isin, name, "", "", "", "", null, List.of(), "", type));
    }
}
