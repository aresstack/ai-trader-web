package com.aresstack.aitrader.application.research;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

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
}
