package demo.ui.fx.livetrading;

import com.aresstack.aitrader.application.livetrading.AcceptancePreview;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.livetrading.QuotePartner;
import com.aresstack.aitrader.domain.livetrading.QuoteRequest;
import com.aresstack.aitrader.domain.livetrading.QuoteState;
import com.aresstack.aitrader.domain.livetrading.QuoteStatus;
import com.aresstack.aitrader.domain.livetrading.TradeQuote;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class LiveTradingTextTest {
    private static final Instant T0 = Instant.parse("2026-12-19T10:00:00Z");
    private final Listing listing = new Listing(new ListingId("SYN.LT"), "SYN", "LT", "LiveTrading", "EUR", BigDecimal.ONE);
    private final QuotePartner partner = new QuotePartner("MM", "Market Maker");
    private final QuoteRequest request = new QuoteRequest(listing, OrderDraft.Side.BUY, BigDecimal.TEN, partner, T0);
    private final QuoteState offered = new QuoteState(request, QuoteStatus.OFFERED, java.util.Optional.of(
            new TradeQuote("Q1", partner, new BigDecimal("10.5"), "EUR", BigDecimal.TEN, T0, T0.plusSeconds(15))), "");

    @Test void showsPriceCurrencyQuantityValidityAndCountdown() {
        assertEquals("Kauf 10 Stk. zu 10,5 EUR · Market Maker · gültig bis 10:00:15",
                LiveTradingText.quote(offered, ZoneOffset.UTC));
        assertEquals("Handelbar, noch 15 s", LiveTradingText.status(offered, T0, ZoneOffset.UTC));
        assertEquals("Quote abgelaufen.", LiveTradingText.status(offered, T0.plusSeconds(15), ZoneOffset.UTC));
        assertEquals("Abgelehnt: kein Preis", LiveTradingText.status(
                offered.with(QuoteStatus.REJECTED, "kein Preis"), T0, ZoneOffset.UTC));
    }

    @Test void previewNamesEverythingThatWouldBeTraded() {
        AcceptancePreview preview = new AcceptancePreview("P1", offered, new OrderDraft(listing, OrderDraft.Side.BUY,
                OrderDraft.Type.LIMIT, BigDecimal.TEN, new BigDecimal("10.5"), null, null), T0);
        String text = LiveTradingText.preview(preview, "Synthetik AG", ZoneOffset.UTC);
        assertTrue(text.contains("Kauf · Menge: 10 · Preis: 10,5 EUR"), text);
        assertTrue(text.contains("Kurswert: 105,00 EUR"), text);
        assertTrue(text.contains("Freigabe der Bank"), text);
    }
}
