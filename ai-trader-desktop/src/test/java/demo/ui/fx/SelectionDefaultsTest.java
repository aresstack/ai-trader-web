package demo.ui.fx;

import com.aresstack.aitrader.domain.Instrument;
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
}
