package demo.ui.fx;

import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrokerInstrumentsTest {
    private static Instrument instrument(String id, String isin) {
        return new Instrument(id, "Name " + id, "XETRA", "EUR", isin, "", BigDecimal.ONE, List.of("XETRA"));
    }

    /** The live broker leaves the ISIN field empty and uses the ISIN as instrument id. */
    @Test void anInstrumentWhoseIdIsTheIsinIsFound_andCarriesTheIsin() {
        Optional<Instrument> found = BrokerInstruments.match(List.of(instrument("DE000BASF111", ""), instrument("DE0005557508", "")), "DE0005557508");
        assertEquals("DE0005557508", found.orElseThrow().id());
        assertEquals("DE0005557508", found.orElseThrow().isin());
    }

    @Test void anIsinFieldWinsAndASimilarInstrumentIsNoMatch() {
        assertEquals("X1", BrokerInstruments.match(List.of(instrument("X1", "DE0005557508")), "de0005557508").orElseThrow().id());
        assertTrue(BrokerInstruments.match(List.of(instrument("DE0005557508", "DE000BASF111")), "DE0005557508").isEmpty());
        assertTrue(BrokerInstruments.match(List.of(instrument("OTHER", "")), "DE0005557508").isEmpty());
    }
}
