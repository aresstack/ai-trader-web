package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Reads a report's data from the services of the running program, all of them side by side. Each may be missing or fail; the
 * report is then written without it and says so.
 */
public final class DeskDailySources implements DailySources {
    /** Whoever waits longer for a report believes it is stuck. */
    private static final Duration PATIENCE = Duration.ofSeconds(75);
    private static final int SHORTEST_NAME = 4;

    private final DailyDesk desk;
    private final Duration patience;

    public DeskDailySources(DailyDesk desk) {
        this(desk, PATIENCE);
    }

    DeskDailySources(DailyDesk desk, Duration patience) {
        this.desk = desk;
        this.patience = patience;
    }

    @Override public DailyInputs read(DailyKind kind, Instant now, Consumer<String> progress) {
        try (SideBySide asked = new SideBySide(patience)) {
            if (!desk.connected().getAsBoolean()) asked.missing("Die Verbindung zu " + desk.source() + " fehlt, Kurse und Depot sind vom letzten Mal.");
            progress.accept("Kurse und Nachrichten");
            MarketReader markets = new MarketReader(desk, kind, now);
            DateReader dates = new DateReader(desk, kind, now);
            Supplier<List<DailyInputs.Market>> indexes = markets.indexes(asked);
            Supplier<DailyInputs.World> world = asked.ask("Die Meldungen zur Weltlage ließen sich nicht lesen.", null, new WorldReader(desk, kind, now)::read);
            Supplier<List<DailyInputs.Appointment>> appointments = asked.ask("Der Terminkalender ließ sich nicht lesen.", List.of(), dates::dates);
            Supplier<List<DailyInputs.Rate>> rates = asked.ask("Zinsen und Dollarkurs fehlen.", List.of(), markets::rates);
            ValueReader values = new ValueReader(desk, kind, now, asked, patience.dividedBy(4));
            List<DailyInputs.Value> own = values.read();
            progress.accept("Weltlage und Termine");
            return new DailyInputs(kind, now, desk.zone(), indexes.get(), rates.get(), own, values.depot().orElse(null), world.get(), appointments.get(), dates.ideas(), asked.gaps());
        }
    }

    /**
     * Companies and indexes a model may know as well. A name shorter than four letters is part of too many words, and only whole
     * names count: "Dollar General" is not meant by every "Dollar".
     */
    @Override public Collection<String> knownNames() {
        Set<String> names = new LinkedHashSet<>();
        for (var index : desk.indexes()) names.addAll(MarketPart.names(index.name()));
        for (Watchlist list : desk.watchlists().get()) for (WatchlistEntry entry : list.entries()) names.add(DailyNames.brief(entry.instrumentName()));
        MarketMap companies = desk.companies().get();
        if (companies != null) companies.companies().forEach(company -> names.add(DailyNames.brief(company.name())));
        names.removeIf(name -> name.length() < SHORTEST_NAME);
        return names;
    }
}
