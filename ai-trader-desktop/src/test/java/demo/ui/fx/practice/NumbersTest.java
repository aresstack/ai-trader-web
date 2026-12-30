package demo.ui.fx.practice;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NumbersTest {
    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    @Test void aDotGroupsThousandsAndACommaSeparatesTheDecimals() {
        assertEquals(d("10000"), Numbers.read("10.000").orElseThrow());
        assertEquals(d("1234.5"), Numbers.read("1.234,5 €").orElseThrow());
        assertEquals(d("1234.5"), Numbers.read("1234.5").orElseThrow());
        assertTrue(Numbers.positive("0").isEmpty());
        assertTrue(Numbers.positive("viel").isEmpty());
    }

    @Test void entryFieldsShowPricesAndSumsAsPeopleWriteThem() {
        assertEquals("3,00", Numbers.price(d("3")));
        assertEquals("18,50", Numbers.price(d("18.5")));
        assertEquals("0,125", Numbers.price(d("0.1250")));
        assertEquals("200,00", Numbers.price(d("2E+2")));
        assertEquals("10.000", Numbers.sum(d("10000.00")));
        assertEquals("10.000,50", Numbers.sum(d("10000.5")));
        assertEquals("1000", Numbers.plain(d("1000.0")));
        assertEquals("", Numbers.price(null));
    }

    /** What stands in a field and is not touched stays the same number. */
    @Test void whatIsWrittenIsReadAsTheSameNumber() {
        for (BigDecimal value : List.of(d("0.0001"), d("1.234"), d("999.999"), d("1234567.891"), d("10000"))) {
            assertEquals(0, value.compareTo(Numbers.read(Numbers.price(value)).orElseThrow()), Numbers.price(value));
            assertEquals(0, value.compareTo(Numbers.read(Numbers.plain(value)).orElseThrow()), Numbers.plain(value));
        }
        assertEquals(0, d("1234567.89").compareTo(Numbers.read(Numbers.sum(d("1234567.89"))).orElseThrow()));
    }
}
