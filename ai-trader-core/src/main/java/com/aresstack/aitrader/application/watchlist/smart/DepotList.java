package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** What lies in the depot the windows show, that of the bank or a practice account. */
public final class DepotList extends SharedList {
    private final Holdings holdings;
    private final EntryFinder finder;

    public DepotList(Holdings holdings, EntryFinder finder) {
        super("depot", "Mein Depot", "Alle Werte aus dem Depot, das gerade gewählt ist.");
        this.holdings = holdings;
        this.finder = finder;
    }

    private List<InstrumentRef> held() {
        return holdings.all().stream().map(Holdings.Held::security).toList();
    }

    @Override public List<WatchlistEntry> entries() {
        return Entries.each(held().stream().map(finder::of).flatMap(Optional::stream)
                .sorted(Comparator.comparing(WatchlistEntry::instrumentName, String.CASE_INSENSITIVE_ORDER)));
    }

    @Override public String nothing() {
        Optional<String> account = holdings.account();
        List<InstrumentRef> held = held();
        if (!held.isEmpty()) {
            return held.stream().anyMatch(finder::searching) ? "Die Werte aus deinem Depot werden gesucht …"
                    : "Zu den Werten aus deinem Depot nennt der Broker gerade keinen Handelsplatz.";
        }
        if (account.isEmpty()) return "Dein Depot erscheint hier, sobald du angemeldet bist.";
        return PracticeAccounts.isPractice(account.get()) ? "In deinem Übungskonto liegt gerade nichts." : "In deinem Depot liegt gerade nichts.";
    }

    @Override public String brief() {
        return "Depot";
    }

    @Override List<Subscription> begin() {
        List<Subscription> work = List.of(finder.onChange(this::changed), holdings.onChange(() -> {
            finder.want(held());
            changed();
        }));
        finder.want(held());
        return work;
    }
}
