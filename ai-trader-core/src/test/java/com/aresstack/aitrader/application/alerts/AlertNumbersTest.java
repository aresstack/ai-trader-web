package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.ChangeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The price of an alarm is the same after a restart, also for a warrant with three digits behind the comma. */
class AlertNumbersTest {
    private static final AlertKinds KINDS = new AlertKinds().register(new PriceCondition.Kind()).register(new ChangeCondition.Kind());

    @ParameterizedTest
    @ValueSource(strings = {"1.234", "0.034", "12.345", "123.456", "1.23", "1.2345", "24300", "24300.5", "1234.567", "5"})
    void aPriceIsReadBackAsItWasWritten(String price) {
        BigDecimal set = new BigDecimal(price);
        assertEquals(0, set.compareTo(AlertText.read(AlertText.plain(set), "")), AlertText.plain(set));
        AlertCondition again = KINDS.restore(PriceCondition.KIND, PriceCondition.below(set).settings());
        assertEquals(0, set.compareTo(((PriceCondition) again).price()));
    }

    @Test void whatEarlierVersionsStoredIsNoThousandEither() {
        AlertCondition again = KINDS.restore(PriceCondition.KIND, Map.of("side", "below", "price", "1.234"));
        assertEquals(0, new BigDecimal("1.234").compareTo(((PriceCondition) again).price()));
    }

    @Test void whatAUserTypesIsReadTheGermanWay() {
        assertEquals(0, new BigDecimal("24300").compareTo(AlertText.read("24.300", "")));
        assertEquals(0, new BigDecimal("1.234").compareTo(AlertText.read("1,234", "")));
        assertEquals(0, new BigDecimal("24300.5").compareTo(AlertText.read("24.300,50 €", "")));
    }
}
