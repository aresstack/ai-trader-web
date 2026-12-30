package demo.ui.fx.chart;

import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which venue's prices stand beside a chart: comparable hours and currency first, then where the share really trades. */
class ComparisonVenueTest {
    /** Everything in these tests is invented; the prefixes only tell the home market. */
    private static final Instrument US_SHARE = share("US0000000001"), GERMAN_SHARE = share("DE0000000001"), OTHER_SHARE = share("XX0000000001");
    private static final Listing TRADEGATE = listing("TDG", "Tradegate", "EUR"), XETRA = listing("ETR", "Xetra", "EUR"),
            NASDAQ = listing("NAS", "Nasdaq", "USD"), STUTTGART = listing("STU", "Stuttgart", "EUR");
    private static final ListingPreference PREFERENCE = ListingPreference.exchange("STU");

    @Test void theExchangeOfTheChartIsTheOneToCompareOn() {
        assertEquals("TDG", chosen(US_SHARE, TRADEGATE, false, NASDAQ, STUTTGART, TRADEGATE));
        assertEquals("ETR", chosen(GERMAN_SHARE, XETRA, false, STUTTGART, TRADEGATE, XETRA));
    }

    @Test void otherwiseTheHomeMarketTradesEveryMinute() {
        assertEquals("NAS", chosen(US_SHARE, XETRA, false, STUTTGART, NASDAQ));
        assertEquals("ETR", chosen(GERMAN_SHARE, NASDAQ, false, STUTTGART, XETRA));
        assertEquals("STU", chosen(OTHER_SHARE, NASDAQ, false, XETRA, STUTTGART), "ohne Heimatbörse gilt die Vorliebe");
    }

    @Test void theExchangeOfAWarrantSaysNothingAboutShares() {
        assertEquals("ETR", chosen(GERMAN_SHARE, STUTTGART, true, STUTTGART, XETRA));
        assertEquals("NAS", chosen(US_SHARE, STUTTGART, true, STUTTGART, NASDAQ));
    }

    @Test void anIndexIsTakenWhereThePreferenceSays() {
        Instrument index = new Instrument("DEMO-INDEX", "Demo-Index", "", "PKT", "", "", BigDecimal.ONE, List.of(), "", "Index");
        assertTrue(index.isIndex());
        assertEquals("STU", chosen(index, XETRA, false, XETRA, STUTTGART));
        assertTrue(DesktopComparisons.venue(index, List.of(), XETRA, false, PREFERENCE).isEmpty());
    }

    private static String chosen(Instrument other, Listing charted, boolean product, Listing... listings) {
        return DesktopComparisons.venue(other, List.of(listings), charted, product, PREFERENCE).orElseThrow().exchangeId();
    }

    private static Instrument share(String isin) {
        return new Instrument(isin, "Demo " + isin, "", "", isin, "", BigDecimal.ONE, List.of(), "", "Aktie");
    }

    private static Listing listing(String exchange, String venue, String currency) {
        return new Listing(new ListingId("L-" + exchange), "DEMO", exchange, venue, currency, BigDecimal.ONE);
    }
}
