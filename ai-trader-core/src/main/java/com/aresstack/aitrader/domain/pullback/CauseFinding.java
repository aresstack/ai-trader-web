package com.aresstack.aitrader.domain.pullback;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What the search for the reason of a fall has come to.
 *
 * @param causes  the reasons with their evidence, the most convincing first
 * @param others  reports about the company from the same time that name no reason; shown, not interpreted
 * @param written one sentence a language model formed from these reports and nothing else; empty without one
 * @param silent  sources that could not be asked, each with the reason, e.g. "Finnhub: kein Schlüssel hinterlegt"
 * @param at      when it was searched; null while it was not
 */
public record CauseFinding(State state, List<PullbackCause> causes, List<CauseReport> others, String written, List<String> silent, Instant at) {
    public enum State {
        /** Nobody has looked yet. */
        OPEN,
        SEARCHING,
        /** At least one reason with evidence. */
        FOUND,
        /** The sources were asked and nothing fits the time of the fall. */
        NONE
    }

    public static final CauseFinding OPEN = new CauseFinding(State.OPEN, List.of(), List.of(), "", List.of(), null);

    public CauseFinding {
        Objects.requireNonNull(state, "state");
        causes = causes == null ? List.of() : List.copyOf(causes);
        others = others == null ? List.of() : List.copyOf(others);
        written = written == null ? "" : written.strip();
        silent = silent == null ? List.of() : List.copyOf(silent);
        if (state == State.FOUND && causes.isEmpty()) throw new IllegalArgumentException("A found reason needs a cause");
    }

    public static CauseFinding of(List<PullbackCause> causes, List<CauseReport> others, List<String> silent, Instant at) {
        return new CauseFinding(causes.isEmpty() ? State.NONE : State.FOUND, causes, others, "", silent, at);
    }

    /** The same while the sources are asked again; what is known stays. */
    public CauseFinding searching() {
        return new CauseFinding(causes.isEmpty() ? State.SEARCHING : State.FOUND, causes, others, written, silent, at);
    }

    /**
     * The same for a price that moved no more than on any other day: a report then has to be weighty to be called the
     * reason. What the weaker ones say stays among the reports of that time, and what the prices themselves say stays too.
     *
     * @param least strength a reported reason needs, 0 to 1
     */
    public CauseFinding weighty(double least) {
        List<PullbackCause> kept = causes.stream().filter(cause -> cause.reports().isEmpty() || cause.strength() >= least).toList();
        if (kept.size() == causes.size()) return this;
        List<CauseReport> rest = new ArrayList<>();
        for (PullbackCause cause : causes) if (!kept.contains(cause)) rest.addAll(cause.reports());
        for (CauseReport report : others) if (!rest.contains(report)) rest.add(report);
        return new CauseFinding(state == State.FOUND && kept.isEmpty() ? State.NONE : state, kept, rest, written, silent, at);
    }

    /** The same with a sentence about the reason; the reason it speaks of moves to the front. */
    public CauseFinding write(PullbackCause about, String sentence) {
        List<PullbackCause> order = new ArrayList<>(causes);
        order.remove(about);
        order.add(0, about);
        List<CauseReport> rest = others.stream().filter(report -> !about.reports().contains(report)).toList();
        return new CauseFinding(State.FOUND, order, rest, sentence, silent, at);
    }

    public Optional<PullbackCause> leading() {
        return causes.stream().findFirst();
    }

    /**
     * The reason over which shareholders may lose everything, wherever it stands among the others. Where there is one,
     * neither earlier falls nor a plan for an entry say anything about this fall.
     */
    public Optional<PullbackCause> grave() {
        return causes.stream().filter(cause -> cause.kind().grave()).findFirst();
    }

    /** The search is over, whatever came of it. */
    public boolean done() {
        return state == State.FOUND || state == State.NONE;
    }

    /** The reason in half a sentence, for a list. */
    public String brief() {
        return switch (state) {
            case OPEN -> "";
            case SEARCHING -> "wird gesucht";
            case NONE -> others.isEmpty() ? "kein Grund gefunden" : "kein Grund gefunden, " + (others.size() == 1 ? "1 Meldung" : others.size() + " Meldungen");
            case FOUND -> written.isEmpty() ? causes.getFirst().text() : written;
        };
    }
}
