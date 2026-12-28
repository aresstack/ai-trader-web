package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.world.WorldMarketSource;
import com.aresstack.aitrader.application.world.WorldMarkets;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

/**
 * Invented index closes for the globe of the demo mode. Every country gets a calm random walk that depends only
 * on its code and the day, so the same day always shows the same colours and no outside source is asked.
 */
public final class DemoWorldMarkets implements WorldMarketSource {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    private final Clock clock;

    public DemoWorldMarkets(Clock clock) {
        this.clock = clock;
    }

    @Override public Optional<WorldMarkets.Series> closes(LeadIndex index, int sessions) {
        LocalDate today = LocalDate.now(clock.withZone(ZONE));
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = today; days.size() < sessions + 1; day = day.minusDays(1)) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) days.add(0, day);
        }
        double level = 1000 + Math.floorMod(index.countryCode().hashCode(), 9000);
        List<WorldMarkets.DayClose> closes = new ArrayList<>();
        for (LocalDate day : days) {
            // Seeded per country and day: going back in time never changes what a day looked like.
            Random random = new Random(index.countryCode().hashCode() * 31L + day.toEpochDay());
            level *= 1 + Math.max(-0.035, Math.min(0.035, random.nextGaussian() * 0.011));
            closes.add(new WorldMarkets.DayClose(day, BigDecimal.valueOf(level).setScale(2, RoundingMode.HALF_EVEN)));
        }
        return Optional.of(new WorldMarkets.Series(index, "PKT", closes));
    }
}
