package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

class QuoteFormatTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    @Test void formatsGermanNumbersPerKind() {
        assertEquals("1.234,50", QuoteFormat.format(QuoteColumn.LAST, new BigDecimal("1234.5"), BERLIN));
        assertEquals("0,1234", QuoteFormat.format(QuoteColumn.BID, new BigDecimal("0.12345"), BERLIN));
        assertEquals("12.500", QuoteFormat.format(QuoteColumn.VOLUME, new BigDecimal("12500"), BERLIN));
        assertEquals("+1,25", QuoteFormat.format(QuoteColumn.CHANGE_PERCENT, new BigDecimal("1.2549"), BERLIN));
        assertEquals("-0,50", QuoteFormat.format(QuoteColumn.CHANGE, new BigDecimal("-0.5"), BERLIN));
        assertEquals("0,35", QuoteFormat.format(QuoteColumn.SPREAD, new BigDecimal("0.3456"), BERLIN));
        assertEquals("DE0007164600", QuoteFormat.format(QuoteColumn.ISIN, "DE0007164600", BERLIN));
    }

    @Test void missingValuesAreMarkedAndTimesAreShort() {
        assertEquals(QuoteFormat.MISSING, QuoteFormat.format(QuoteColumn.ASK, null, BERLIN));
        assertEquals("05.01.", QuoteFormat.format(QuoteColumn.TIME, Instant.parse("2026-01-05T09:00:00Z"), BERLIN));
        Instant now = Instant.now();
        assertEquals(8, QuoteFormat.format(QuoteColumn.TIME, now, BERLIN).length(), "today shows the time");
        assertEquals(1, QuoteFormat.direction(new BigDecimal("0.1")));
        assertEquals(0, QuoteFormat.direction(null));
    }
}
