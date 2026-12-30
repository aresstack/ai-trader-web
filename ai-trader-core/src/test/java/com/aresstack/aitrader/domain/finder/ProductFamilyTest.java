package com.aresstack.aitrader.domain.finder;

import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductFamilyTest {
    /** The types of the provider's certificate finder; only the values of the first two are known for certain. */
    private static final List<FinderOption> OFFERED = List.of(new FinderOption("", "Alle"), new FinderOption("HEBEL", "Hebel (Knock-Out)"),
            new FinderOption("DISCOUNT", "Discount"), new FinderOption("X1", "Index"), new FinderOption("X2", "Basket"),
            new FinderOption("X3", "Aktienanleihen"), new FinderOption("X4", "Bandbreite"), new FinderOption("X5", "Outperformance"),
            new FinderOption("X6", "Express"), new FinderOption("X7", "Bonus"), new FinderOption("X8", "Kapitalschutz"));

    @Test
    void everyKindSomebodyCanBuyBelongsToExactlyOneFamily() {
        Set<ProductType> unknown = Set.of(ProductType.OTHER_CERTIFICATE, ProductType.UNKNOWN);
        for (ProductType type : ProductType.values()) assertEquals(!unknown.contains(type), ProductFamily.of(type).isPresent(), type.name());
        assertEquals(ProductFamily.KNOCK_OUT, ProductFamily.of(ProductType.TURBO_SHORT).orElseThrow());
        assertEquals(ProductFamily.DISCOUNT_WARRANT, ProductFamily.of(ProductType.DISCOUNT_CALL).orElseThrow());
    }

    @Test
    void everyTypeOfTheCertificateFinderIsCovered() {
        List<String> covered = Arrays.stream(ProductFamily.values()).filter(family -> family.finder().orElse(null) == FinderKind.CERTIFICATES)
                .map(family -> family.providerType(OFFERED).orElseThrow(() -> new AssertionError(family.name())).label()).distinct().sorted().toList();
        assertEquals(OFFERED.stream().map(FinderOption::label).filter(label -> !"Alle".equals(label)).sorted().toList(), covered);
        assertTrue(ProductFamily.WARRANT.providerType(OFFERED).isEmpty());
        // A finder that no longer offers a type says so instead of showing something else.
        assertTrue(ProductFamily.EXPRESS.providerType(OFFERED.subList(0, 3)).isEmpty());
    }

    @Test
    void eachExpectationHasItsProducts() {
        assertEquals(List.of(ProductFamily.WARRANT, ProductFamily.DISCOUNT_WARRANT, ProductFamily.KNOCK_OUT, ProductFamily.FACTOR, ProductFamily.BONUS),
                ProductFamily.suitedTo(View.FALLS));
        assertEquals(List.of(ProductFamily.DISCOUNT_WARRANT, ProductFamily.DISCOUNT, ProductFamily.BONUS, ProductFamily.EXPRESS, ProductFamily.REVERSE_CONVERTIBLE),
                ProductFamily.suitedTo(View.SIDEWAYS));
        assertEquals(ProductFamily.values().length - 1, ProductFamily.suitedTo(View.RISES).size());
        assertEquals(ProductType.CLASSIC_PUT, ProductFamily.WARRANT.type(View.FALLS).orElseThrow());
        assertTrue(ProductFamily.WARRANT.type(View.SIDEWAYS).isEmpty());
    }

    @Test
    void everyFamilyIsExplainedInShortSentences() {
        for (ProductFamily family : ProductFamily.values()) {
            assertTrue(family.purpose().length() <= 130, family.name());
            assertTrue(family.risk().length() <= 130, family.name());
            assertFalse(family.explanation().contains("—"), family.name());
        }
        assertEquals(ProductFamily.values().length, Arrays.stream(ProductFamily.values()).map(ProductFamily::purpose).collect(Collectors.toSet()).size());
    }
}
