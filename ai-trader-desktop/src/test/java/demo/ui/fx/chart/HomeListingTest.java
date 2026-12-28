package demo.ui.fx.chart;

import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.Listing;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HomeListingTest {
    private static Listing listing(String exchange, String venue, String currency) {
        return new Listing(new com.aresstack.aitrader.domain.ListingId("L-" + exchange), "DE0007236101", exchange, venue, currency,
                java.math.BigDecimal.ONE);
    }

    @Test void theHomeVenueWinsOverTheFirstListing() {
        List<Listing> listings = List.of(listing("STU", "Stuttgart", "EUR"), listing("FRA", "Frankfurt", "EUR"), listing("ETR", "Xetra", "EUR"));
        assertEquals("ETR", DesktopIndexContributions.homeListing(HomeMarket.GERMANY, listings).orElseThrow().exchangeId());
    }

    @Test void aVenueThatOnlySharesTheCurrencyIsNoHomeVenue() {
        assertTrue(DesktopIndexContributions.homeListing(HomeMarket.GERMANY, List.of(listing("STU", "Stuttgart", "EUR"))).isEmpty());
        assertTrue(DesktopIndexContributions.homeListing(HomeMarket.GERMANY, List.of(listing("ETR", "Xetra", "USD"))).isEmpty());
        assertTrue(DesktopIndexContributions.homeListing(null, List.of(listing("ETR", "Xetra", "EUR"))).isEmpty());
    }
}
