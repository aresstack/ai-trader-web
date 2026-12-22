package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerTable;

import java.util.List;

/**
 * Runs a stored screener profile at one provider. The adapter owns the provider's parameters,
 * paging and column names; callers only see profiles and provider-independent tables.
 *
 * <p>A run must only read the screener's result table: no pages of single stocks, derivatives
 * or quotes. Blocking; call from a worker thread.
 */
public interface ScreenerPort {
    /** Stable provider id stored in profiles, e.g. {@code finviz}. */
    String provider();

    /** Provider name for display and as the source of supplemented fields. */
    String providerName();

    /** Profiles offered on a fresh installation. */
    List<ScreenerProfile> presets();

    /**
     * Take filters, view and order from a screener link of the provider. Personal parts of the
     * link such as a stored preset are dropped.
     *
     * @throws IllegalArgumentException when the link is not a screener link of this provider
     */
    ScreenerProfile profileFromLink(String id, String name, String link);

    /**
     * Take over the filters of another provider's profile, when this provider understands them.
     *
     * @throws IllegalArgumentException when it does not; the message names the filter
     */
    default ScreenerProfile adopt(String id, String name, ScreenerProfile other) {
        throw new IllegalArgumentException(providerName() + " kann Profile anderer Anbieter nicht übernehmen.");
    }

    /** True when the provider has a page of its own that shows the profile, see {@link #link}. */
    default boolean hasPage() {
        return true;
    }

    /** Filters, view and order in the user's language. */
    Description describe(ScreenerProfile profile);

    /** The address that shows the profile at the provider, for the user's browser. */
    String link(ScreenerProfile profile);

    /** True when the configured access allows reading the result table without the user's help. */
    boolean directAccess();

    /**
     * Read the whole result table through the permitted direct access.
     *
     * @throws ScreenerException when direct access is not available or the read failed
     */
    ScreenerTable fetch(ScreenerProfile profile);

    /**
     * Read result tables the user copied from the provider's page, header line included. Several
     * pages may follow each other in the text.
     *
     * @throws ScreenerException when no result table with a header line is found
     */
    ScreenerTable read(ScreenerProfile profile, String copiedText);

    /**
     * @param filters  one label per filter code, in profile order
     * @param universe name of the index the profile is restricted to, e.g. {@code S&P 500}; empty when none
     */
    record Description(List<String> filters, String view, String order, String universe) {
        public Description {
            filters = List.copyOf(filters);
            view = view == null ? "" : view;
            order = order == null ? "" : order;
            universe = universe == null ? "" : universe;
        }
    }

    /** A screener run that could not be read; the message is shown to the user. */
    final class ScreenerException extends RuntimeException {
        public ScreenerException(String message) {
            super(message);
        }

        public ScreenerException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
