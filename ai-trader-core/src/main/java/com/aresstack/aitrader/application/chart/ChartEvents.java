package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What happened to a security, for the small marks at the time axis of its charts: reports, dividends, analysts' calls,
 * news, the user's own purchases and sales, dates of the economy. A part of the program that knows such events registers
 * a {@link Source}; the charts ask here and draw. So neither side knows the other.
 *
 * <p>Thread-safe. The charts ask on a thread of their own, never on that of the interface. All of them share it, so a
 * source answers from memory, reads what is missing somewhere else and calls {@link #changed()} when there is more.
 */
public final class ChartEvents {
    /** In the order the user reads them, the most telling first; where several share a mark, the first gives it its letter. */
    public enum Kind {
        REPORT("Quartalszahlen", "Q"),
        TRADE("Eigene Käufe und Verkäufe", "K"),
        DIVIDEND("Dividende", "D"),
        ANALYST("Analysten", "A"),
        NEWS("Nachrichten", "N"),
        ECONOMY("Wirtschaftsdaten und Notenbanken", "W");

        private final String label;
        private final String sign;

        Kind(String label, String sign) {
            this.label = label;
            this.sign = sign;
        }

        public String label() {
            return label;
        }

        /** The letter in its marks. */
        public String sign() {
            return sign;
        }
    }

    /**
     * @param id     names the event within its source and stays the same while the program runs
     * @param sign   the letter in the mark; that of the kind where blank
     * @param at     the moment from which on a price can answer it: the opening for what was published before it, the close
     *               for what came after it, the beginning of the day for what only has a date
     * @param when   the time as far as it is documented, e.g. "Di 29.12., nach Handelsschluss"
     * @param title  what happened, in a few words
     * @param text   one or two sentences more; may be empty
     * @param strong whether it usually moves the price, so that its mark stands out
     * @param open   what a click on it opens, e.g. "Nachricht öffnen"; empty where there is nothing to open
     */
    public record Event(String id, Kind kind, String sign, Instant at, String when, String title, String text, boolean strong, String open) {
        public Event {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(at, "at");
            sign = sign == null || sign.isBlank() ? kind.sign() : sign.strip();
            when = when == null ? "" : when;
            title = title == null || title.isBlank() ? kind.label() : title.strip();
            text = text == null ? "" : text.strip();
            open = open == null ? "" : open;
        }
    }

    /**
     * What a chart shows. Events up to the end of the coming day belong into the answer as well: the chart brings each
     * mark in when its time has come.
     *
     * @param listing the venue the chart shows, or null
     * @param from    nothing before this moment is wanted
     * @param daily   whether a candle is a whole day; what moves a price for minutes only is left out there
     */
    public record Query(Instrument instrument, Listing listing, Instant from, boolean daily) {
        public Query {
            Objects.requireNonNull(instrument, "instrument");
            Objects.requireNonNull(from, "from");
        }
    }

    public interface Source {
        /** What it can tell about at all; it is asked only while a chart shows one of these kinds. */
        Set<Kind> kinds();

        List<Event> events(Query query);

        /**
         * Why there never is anything of this kind for this security, e.g. "Ein Index veröffentlicht keine Quartalszahlen.";
         * empty where there can be.
         */
        default String missing(Kind kind, Instrument instrument) {
            return "";
        }

        /** The user reads what is written about an event; there may be more to find out for him, e.g. its German version. Must not block. */
        default void looked(Event event) {
        }

        /** The user clicked an event. */
        default void open(Event event, Instrument instrument, Listing listing) {
        }
    }

    /** An event together with the part of the program it belongs to. */
    public record Shown(Source source, Event event) {
    }

    private final List<Source> sources = new CopyOnWriteArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Map<Object, Query> charts = new ConcurrentHashMap<>();

    public Subscription register(Source source) {
        sources.add(Objects.requireNonNull(source, "source"));
        changed();
        return () -> {
            sources.remove(source);
            changed();
        };
    }

    /** A source calls this when it knows more than before, on any thread. */
    public void changed() {
        listeners.forEach(Runnable::run);
    }

    /** Called on any thread whenever events may have changed, until closed. */
    public Subscription listen(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** A chart tells what it shows, and null once it shows nothing any more. */
    public void showing(Object chart, Query query) {
        if (query == null) charts.remove(chart);
        else charts.put(chart, query);
    }

    /**
     * Whether a chart shows this security at this moment. A source that has to read pages about a company waits a little
     * and asks here again, so that leafing through a list reads nothing.
     */
    public boolean onScreen(Instrument instrument) {
        return charts.values().stream().anyMatch(query -> query.instrument().id().equals(instrument.id()));
    }

    /** The events of these kinds, earliest first; a source that fails is left out. */
    public List<Shown> events(Query query, Collection<Kind> kinds) {
        List<Shown> all = new ArrayList<>();
        for (Source source : sources) {
            try {
                if (source.kinds().stream().noneMatch(kinds::contains)) continue;
                for (Event event : source.events(query)) {
                    if (kinds.contains(event.kind()) && !event.at().isBefore(query.from())) all.add(new Shown(source, event));
                }
            } catch (RuntimeException failure) {
                System.getLogger(ChartEvents.class.getName()).log(System.Logger.Level.WARNING, "Ereignisse fehlen im Chart", failure);
            }
        }
        all.sort(java.util.Comparator.comparing(shown -> shown.event().at()));
        return all;
    }

    /** Why a chart of this security never shows events of a kind; empty where it can. */
    public String missing(Kind kind, Instrument instrument) {
        String reason = "Dafür gibt es noch keine Quelle.";
        for (Source source : sources) {
            if (!source.kinds().contains(kind)) continue;
            reason = instrument == null ? "" : source.missing(kind, instrument);
            if (reason.isEmpty()) return "";
        }
        return reason;
    }
}
