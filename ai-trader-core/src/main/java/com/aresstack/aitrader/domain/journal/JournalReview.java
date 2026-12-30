package com.aresstack.aitrader.domain.journal;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** The finished trades of one account, as a whole and sorted by what they have in common. */
public record JournalReview(JournalFigures all, Map<Aspect, List<Group>> groups) {
    /** What trades are compared by. */
    public enum Aspect {
        REASON("Grund", "Warum du gekauft hast"),
        PRODUCT("Papierart", "Aktie, Schein, Zertifikat oder Fonds"),
        HELD("Haltedauer", "Wie lange du gehalten hast"),
        SECURITY("Wertpapier", "Jedes Papier für sich"),
        HOUR("Tageszeit", "Wann du gekauft hast");

        private final String label;
        private final String about;

        Aspect(String label, String about) {
            this.label = label;
            this.about = about;
        }

        public String label() {
            return label;
        }

        public String about() {
            return about;
        }
    }

    /** Trades with something in common, e.g. all warrants. */
    public record Group(String name, List<JournalTrade> trades, JournalFigures figures) {
    }

    static final String SAME_DAY = "am selben Tag";
    private static final String NO_REASON = "ohne Angabe", NO_TIME = "Uhrzeit unbekannt";

    public static JournalReview of(Collection<JournalTrade> trades) {
        List<JournalTrade> counted = trades.stream().filter(JournalTrade::counted).toList();
        Map<Aspect, List<Group>> groups = new LinkedHashMap<>();
        for (Aspect aspect : Aspect.values()) groups.put(aspect, groups(counted, aspect));
        return new JournalReview(JournalFigures.of(counted), groups);
    }

    /** The groups by one aspect, what cost most first. */
    static List<Group> groups(Collection<JournalTrade> counted, Aspect aspect) {
        Function<JournalTrade, String> name = switch (aspect) {
            case REASON -> trade -> trade.reason() == null ? NO_REASON : trade.reason().label();
            case PRODUCT -> trade -> trade.product().label();
            case HELD -> JournalReview::held;
            case SECURITY -> trade -> trade.instrument().label();
            case HOUR -> JournalReview::hour;
        };
        Map<String, List<JournalTrade>> sorted = new LinkedHashMap<>();
        counted.forEach(trade -> sorted.computeIfAbsent(name.apply(trade), key -> new ArrayList<>()).add(trade));
        return sorted.entrySet().stream().map(group -> new Group(group.getKey(), List.copyOf(group.getValue()), JournalFigures.of(group.getValue())))
                .sorted(Comparator.comparing((Group group) -> group.figures().total())).toList();
    }

    /** Whether a group has a name of its own, i.e. the journal knows what its trades have in common. */
    static boolean known(Group group) {
        return !group.name().equals(NO_REASON) && !group.name().equals(NO_TIME);
    }

    /** In calendar days, so that it also works where the bank tells only the day. */
    private static String held(JournalTrade trade) {
        long days = ChronoUnit.DAYS.between(LocalDate.ofInstant(trade.opened(), JournalTrades.ZONE), LocalDate.ofInstant(trade.ended(), JournalTrades.ZONE));
        if (days <= 0) return SAME_DAY;
        return days <= 7 ? "bis eine Woche" : days <= 31 ? "bis einen Monat" : "länger als einen Monat";
    }

    private static String hour(JournalTrade trade) {
        if (!trade.first().timeKnown()) return NO_TIME;
        LocalTime time = LocalTime.ofInstant(trade.opened(), JournalTrades.ZONE);
        if (time.isBefore(LocalTime.of(9, 30))) return "bis 9:30 Uhr";
        if (time.isBefore(LocalTime.NOON)) return "9:30 bis 12 Uhr";
        if (time.isBefore(LocalTime.of(15, 30))) return "12 bis 15:30 Uhr";
        return time.isBefore(LocalTime.of(17, 30)) ? "15:30 bis 17:30 Uhr" : "nach 17:30 Uhr";
    }
}
