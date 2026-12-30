package demo.ui.fx.chart;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.List;

/**
 * Where the securities beside a chart come from. An answer may take a round trip to the broker, so nothing here
 * is called on the JavaFX thread. What does not exist is answered with a reason in the user's words; a lost
 * connection is thrown.
 *
 * <p>A subject is an ISIN, or one of the three names that follow the charted security: a chart that compares a
 * share with its index shows the index of the next share as well.
 */
public interface ComparisonSource {
    String INDEX = "@index", SECTOR = "@sector", UNDERLYING = "@underlying";

    /** Whether the subject follows the charted security. */
    static boolean relative(String subject) {
        return subject.startsWith("@");
    }

    /**
     * A security with the venue its prices are read at.
     *
     * @param label its name, short enough for the end of a line
     */
    record Target(Instrument instrument, Listing listing, String label) {
    }

    /** @param target null when there is none; the reason then says why */
    record Found(Target target, String reason) {
        public static Found of(Target target) {
            return new Found(target, "");
        }

        public static Found none(String reason) {
            return new Found(null, reason);
        }
    }

    /**
     * One entry of the list to choose from.
     *
     * @param title  what the list calls it: as completely as needed to tell it from its neighbours
     * @param label  what the chart calls it, see {@link Target#label}
     * @param detail what it is, e.g. "Index" or "Aktie · 865985"; may be empty
     * @param reason why it cannot be chosen; empty when it can
     */
    record Offer(String subject, String title, String label, String detail, String reason) {
        public boolean available() {
            return reason.isEmpty();
        }
    }

    /** @param hint what to know about the list, e.g. that nothing was found; may be empty */
    record Hits(List<Offer> offers, String hint) {
        public Hits {
            offers = List.copyOf(offers);
        }
    }

    /** The security a subject stands for beside this chart, at the venue that fits the chart's own. */
    Found find(String subject, Instrument charted, Listing listing);

    /** What the charted security is naturally compared with: what moves it, its index, its industry. */
    List<Offer> natural(Instrument charted, Listing listing);

    /** The main indexes; {@code charted} itself is left out. */
    List<Offer> indexes(Instrument charted);

    /** What the broker finds for a name, an ISIN or a WKN. */
    Hits search(String text);

    /** Told when something that was not known before may be known now, on any thread. */
    Subscription onChange(Runnable listener);
}
