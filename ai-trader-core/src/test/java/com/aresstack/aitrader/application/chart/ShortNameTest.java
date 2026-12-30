package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Names as people say them, from names as a provider writes them. */
class ShortNameTest {
    @Test void theLegalFormAndTheNominalValueAreNoPartOfTheName() {
        assertEquals("NVIDIA", ShortName.of("NVIDIA CORP. DL-,001"));
        assertEquals("Demo Motoren", ShortName.of("Demo Motoren AG"));
        assertEquals("SIEMENS", ShortName.of("SIEMENS AG NA O.N."));
        assertEquals("Demo Brauerei", ShortName.of("Demo Brauerei AG & Co. KGaA Vorzugsaktien o.N."));
        assertEquals("ALPHABET", ShortName.of("ALPHABET INC. CL. A DL-,001"));
        assertEquals("DEMO LAB USA", ShortName.of("DEMO LAB USA INC. -,0001"));
        assertEquals("S&P 500", ShortName.of("S&P 500 INDEX,RTH"));
        assertEquals("DAX", ShortName.of("DAX Performance-Index"));
        assertEquals("Demo-US-Index", ShortName.of("Demo-US-Index"));
        assertEquals("AG", ShortName.of("AG"), "das erste Wort bleibt immer");
    }

    @Test void aLongNameEndsWithAWholeWord() {
        assertEquals("First Interstate", ShortName.of("First Interstate Bancsystem of Montana Inc."));
        assertEquals("MUENCHENER.RUECKV…", ShortName.of("MUENCHENER.RUECKVERSICHERUNGS"));
        assertEquals("First Interstate Bancsystem of Montana", ShortName.whole("First Interstate Bancsystem of Montana Inc."));
    }

    @Test void aSearchGetsTheWholeName() {
        assertEquals("First Interstate Bancsystem of Montana", ShortName.whole("First Interstate Bancsystem of Montana Inc."));
        assertEquals("", ShortName.whole(null));
    }

    @Test void withoutANameTheSymbolStandsForIt() {
        assertEquals("DMO", ShortName.of(new Instrument("I", "", "", "", "DE000DEMO018", "DEMO01", null, List.of(), "DMO", "Aktie")));
        assertEquals("DEMO01", ShortName.of(new Instrument("I", "", "", "", "DE000DEMO018", "DEMO01", null, List.of(), "", "Aktie")));
        assertEquals("", ShortName.of((String) null));
        assertEquals("", ShortName.of((Instrument) null));
    }
}
