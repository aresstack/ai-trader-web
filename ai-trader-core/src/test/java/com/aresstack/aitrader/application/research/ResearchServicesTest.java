package com.aresstack.aitrader.application.research;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResearchServicesTest {
    interface Calendar extends AutoCloseable {
        @Override void close();
    }

    @Test void findsWhatWasProvidedAndNothingElse() {
        ResearchServices services = new ResearchServices();
        assertTrue(services.find(Calendar.class).isEmpty());
        Calendar calendar = () -> { };
        services.provide(Calendar.class, calendar);
        assertSame(calendar, services.find(Calendar.class).orElseThrow());
    }

    @Test void closesProvidedServices() {
        ResearchServices services = new ResearchServices();
        AtomicBoolean closed = new AtomicBoolean();
        services.provide(Calendar.class, () -> closed.set(true));
        services.close();
        assertTrue(closed.get());
    }

    @Test void focusKeepsUniversePeriodAndSelectionAcrossViews() {
        ResearchFocus focus = new ResearchServices().focus();
        List<ResearchFocus.State> seen = new ArrayList<>();
        Runnable stop = focus.listen(seen::add);
        focus.period(ResearchFocus.Period.WEEK);
        focus.symbol("DEMO");
        focus.symbol("DEMO");
        assertEquals(2, seen.size());
        assertEquals(new ResearchFocus.State("sp500", ResearchFocus.Period.WEEK, "DEMO", ""), focus.state());
        stop.run();
        focus.group("Demo-Branche");
        assertEquals(2, seen.size());
    }
}
