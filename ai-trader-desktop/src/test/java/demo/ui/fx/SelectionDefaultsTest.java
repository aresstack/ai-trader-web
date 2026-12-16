package demo.ui.fx;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class SelectionDefaultsTest {
    @Test void prefersExactIdentifierBeforeFirstResult() {
        Instrument first = new Instrument("other", "Other", "", "", "XX", "OTHER", null, Collections.emptyList());
        Instrument exact = new Instrument("DE123", "Exact", "", "", "DE123", "ABC123", null, Collections.emptyList());
        assertSame(exact, SelectionDefaults.instrument(Arrays.asList(first, exact), "abc123").get());
        assertSame(first, SelectionDefaults.instrument(Arrays.asList(first, exact), "name").get());
        assertFalse(SelectionDefaults.instrument(Collections.emptyList(), "name").isPresent());
    }

    @Test void prefersConfiguredExchangeAndFallsBackToFirst() {
        Listing other = new Listing(new ListingId("SYNTH.IX"), "SYNTH", "IX", "", "", null);
        Listing frankfurt = new Listing(new ListingId("SYNTH.FRA"), "SYNTH", "FRA", "", "", null);
        assertSame(frankfurt, SelectionDefaults.listing(Arrays.asList(other, frankfurt), "fra").get());
        assertSame(other, SelectionDefaults.listing(Arrays.asList(other, frankfurt), "STU").get());
        assertEquals("IX", other.venue());
        assertFalse(SelectionDefaults.listing(Collections.emptyList(), "FRA").isPresent());
    }
}
