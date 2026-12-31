package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.domain.Instrument;

import java.util.List;
import java.util.Optional;

/**
 * What goes on in the world around a company: the running events that reach it and the countries it does business with, in
 * words. The window "Weltlage" knows it; a page about the company only shows it and leads there.
 *
 * @param verdict  what the events mean together, "Eher Gegenwind: 3 von 4 Vorgängen schaden ihr"
 * @param basis    what the verdict stands on, for whoever asks
 * @param events   those that say most first
 * @param business where it sells and where it buys, a line each; empty when nobody has read it yet
 */
public record WorldAround(String verdict, String basis, List<Event> events, List<Line> business) {
    /**
     * @param id        by which the window finds it
     * @param title     "US-Zölle auf Halbleiter"
     * @param heading   where the reports see it going, "Zölle kommen oder steigen"; may be empty
     * @param effect    what that means for the company, with an arrow: "↘ Gegenwind"
     * @param certainty how sure the connection is: "belegt", "wahrscheinlich", "Vermutung"
     * @param reason    why, in a few sentences
     * @param next      what is decided next and when; may be empty
     */
    public record Event(String id, String title, String heading, String effect, String certainty, String reason, String next) {
    }

    /**
     * @param text   "Umsatz: China 22 %, Taiwan 14 %"
     * @param reason the same in sentences, with the time they are about and their source
     */
    public record Line(String text, String reason) {
    }

    public WorldAround {
        events = List.copyOf(events);
        business = List.copyOf(business);
    }

    /** Who follows the world; to be found among the research services. */
    public interface Source {
        /** What is known without asking anybody; empty as long as nobody has read the events. */
        Optional<WorldAround> known(Instrument company);

        /**
         * Reads the events again when they are old. Blocking.
         *
         * @return empty for a security that is no company
         * @throws RuntimeException with a sentence for the user when nothing could be read
         */
        Optional<WorldAround> read(Instrument company);
    }
}
