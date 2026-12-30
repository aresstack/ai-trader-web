package com.aresstack.aitrader.adapter.local.product;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class JsonProductLinkStoreTest {
    private static final Instrument WARRANT = new Instrument("DEMO-W", "Demo Call", "Demo Stuttgart", "EUR", "", "DEMOW1", BigDecimal.ONE,
            List.of("DEMO-STU"), "", "Optionsschein", "Demo Emittent");
    private static final Instrument SHARE = new Instrument("DEMO-A", "Demo Industrie AG", "", "EUR", "", "DEMOA1", null, List.of("XETRA"), "DMO", "Aktie");
    private static final Instrument INDEX = new Instrument("DEMO-I", "Demo Index", "", "PKT", "", "", null, List.of("IX"), "", "Index");

    @TempDir Path folder;

    private Path file() {
        return folder.resolve("product/links.json");
    }

    private JsonProductLinkStore store() {
        return new JsonProductLinkStore(file());
    }

    private static ProductLink warrant() {
        DerivativeTerms terms = new DerivativeTerms(InstrumentRef.of(WARRANT), ProductType.DISCOUNT_CALL, Optional.of(new UnderlyingId("WKN:DEMOA1")),
                "EUR", "EUR", new BigDecimal("90"), new BigDecimal("110.50"), null, new BigDecimal("0.1"), LocalDate.of(2026, 6, 19), LocalDate.of(2026, 6, 26),
                Money.eur("0.001"), false, false, "Demo Emittent", Set.of("minimumAmount"), "Demo-Produktblatt", Instant.parse("2026-03-02T09:30:00Z"));
        return ProductLink.searching(WARRANT).withTerms(terms, Optional.of(LocalDate.of(2026, 6, 18)), Instant.parse("2026-03-02T09:30:00Z"))
                .to(SHARE, Optional.of(new Listing(new ListingId("DEMO-A.XETRA"), "DEMO-A", "XETRA", "Demo Xetra", "EUR", BigDecimal.ONE)));
    }

    @Test void nothingKeptYet() {
        assertEquals(List.of(), store().load());
    }

    @Test void everyKindOfAnswerComesBackUnchanged() {
        List<ProductLink> links = List.of(warrant(), ProductLink.itself(INDEX), ProductLink.searching(WARRANT).between(List.of(SHARE, INDEX)),
                ProductLink.searching(WARRANT).decided(SHARE));
        store().save(links);
        assertEquals(links, store().load());
    }

    @Test void anUnreadableLinkIsLeftOutAndTheOthersStay() throws Exception {
        store().save(List.of(warrant(), ProductLink.itself(SHARE)));
        Files.writeString(file(), Files.readString(file()).replace("DISCOUNT_CALL", "KIND_OF_A_LATER_VERSION"));
        assertEquals(List.of(ProductLink.itself(SHARE)), store().load());
    }

    @Test void aDamagedFileCountsAsNothingKept() throws Exception {
        Files.createDirectories(file().getParent());
        Files.writeString(file(), "{ not json");
        assertEquals(List.of(), store().load());
    }
}
