package com.aresstack.aitrader.application.sources;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Whether a provider delivers data right now, as the program itself experienced it.
 *
 * @param need      what it waits for; {@link SourceNeed#NOTHING} when nothing is missing
 * @param parts     what was asked of it in this run, each part with its own outcome
 * @param delivered when it last delivered anything, also in an earlier run; null when it never did
 */
public record SourceStatus(DataSource source, State state, SourceNeed need, List<Part> parts, Instant delivered) {
    public enum State {
        /** Every part that was asked delivered. */
        DELIVERS("liefert"),
        /** Some parts delivered, others did not. */
        PARTLY("liefert teilweise"),
        /** It answers, but had nothing to give yet. */
        EMPTY("antwortet, hat aber noch nichts geliefert"),
        /** The first answer is pending. */
        ASKING("wird gerade gefragt"),
        /** Not asked since the program started. */
        UNTRIED("noch nicht gefragt"),
        /** The last request failed. */
        FAILED("liefert nicht"),
        /** It waits for something only the user can give. */
        WAITS("wartet"),
        /** Switched off by the user. */
        OFF("ausgeschaltet");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * One thing a provider delivers, e.g. its news.
     *
     * @param reason    why it gave nothing; empty when it delivered
     * @param help      what the user can do about the reason
     * @param items     how much the last delivery held
     * @param asked     when it was last asked
     * @param delivered when it last delivered in this run; null when it did not
     * @param took      how long the last answer took
     */
    public record Part(String name, State state, String reason, SourceNeed.Kind help, int items, Instant asked, Instant delivered, Duration took) {
        public Part {
            Objects.requireNonNull(name, "name");
            reason = reason == null ? "" : reason.strip();
            help = help == null ? SourceNeed.Kind.NOTHING : help;
            took = took == null ? Duration.ZERO : took;
        }

        /** Name and how much came, e.g. "Nachrichten 50"; the number is left out where there is only one thing to give. */
        public String text() {
            return items > 1 ? name + " " + items : name;
        }
    }

    public SourceStatus {
        Objects.requireNonNull(source, "source");
        state = state == null ? State.UNTRIED : state;
        need = need == null ? SourceNeed.NOTHING : need;
        parts = parts == null ? List.of() : List.copyOf(parts);
    }

    /** When it was last asked in this run; null when it was not. */
    public Instant asked() {
        return parts.stream().map(Part::asked).filter(Objects::nonNull).max(Instant::compareTo).orElse(null);
    }

    /** True when the user should know: it gives nothing, or not everything, although it is switched on. */
    public boolean troubled() {
        return state == State.FAILED || state == State.PARTLY || state == State.WAITS;
    }

    /** Why it gives nothing or not everything; empty when there is nothing to explain. */
    public String reason() {
        if (state == State.WAITS || state == State.OFF) return need.text();
        List<Part> failed = parts.stream().filter(part -> part.state() == State.FAILED).toList();
        if (failed.isEmpty()) return "";
        // A reason several parts share is said once.
        Map<String, List<String>> names = new LinkedHashMap<>();
        for (Part part : failed) names.computeIfAbsent(part.reason(), reason -> new ArrayList<>()).add(part.name());
        if (parts.size() == failed.size() && names.size() == 1) return failed.get(0).reason();
        List<String> reasons = new ArrayList<>();
        names.forEach((reason, shared) -> reasons.add(String.join(", ", shared) + ": " + reason));
        return String.join("; ", reasons);
    }

    /** The step the user can take; {@link SourceNeed.Kind#NOTHING} when there is none. */
    public SourceNeed.Kind help() {
        if (need.missing()) return need.kind();
        return parts.stream().filter(part -> part.state() == State.FAILED).map(Part::help)
                .filter(kind -> kind != SourceNeed.Kind.NOTHING).findFirst().orElse(SourceNeed.Kind.NOTHING);
    }

    /** State and reason in one line, the same words in the window, in the log and for the advisors. */
    public String text() {
        String reason = reason();
        if (state == State.OFF) return state.label();
        return reason.isEmpty() ? state.label() : state.label() + ": " + reason;
    }
}
