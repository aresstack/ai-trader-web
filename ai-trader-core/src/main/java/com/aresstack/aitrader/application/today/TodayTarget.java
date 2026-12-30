package com.aresstack.aitrader.application.today;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.Objects;

/**
 * Where a line or a card title of the page "Heute" leads.
 *
 * @param window     the window that opens or comes to the front
 * @param reference  one thing in that window, e.g. the id of a news article; empty for the window as a whole
 * @param instrument the security the line is about; null when it is about none
 * @param listing    the venue its price comes from; null leaves the choice to the window
 */
public record TodayTarget(PanelKind window, String reference, Instrument instrument, Listing listing) {
    public TodayTarget {
        Objects.requireNonNull(window, "window");
        reference = reference == null ? "" : reference;
    }

    /** A window as a whole. */
    public static TodayTarget window(PanelKind window) {
        return new TodayTarget(window, "", null, null);
    }

    /** One thing in a window, by the id that window knows it by. */
    public static TodayTarget in(PanelKind window, String reference) {
        return new TodayTarget(window, reference, null, null);
    }

    /** The chart of a security. */
    public static TodayTarget chart(Instrument instrument, Listing listing) {
        return new TodayTarget(PanelKind.CHART, "", Objects.requireNonNull(instrument, "instrument"), listing);
    }

    /** The same place, and the line is about this security: its own actions are offered on it as well. */
    public TodayTarget about(Instrument security, Listing venue) {
        return new TodayTarget(window, reference, security, venue);
    }
}
