package demo.ui.fx.settings;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VenuePageTest {
    @Test void venueCodesMayBeSeparatedAnyWay() {
        assertEquals(List.of("XTR", "TDG", "FRA", "STU"), VenuePage.codes(" xtr; tdg,fra  STU,"));
        assertEquals(List.of(), VenuePage.codes(" , "));
        assertEquals(List.of(), VenuePage.codes(null));
    }
}
