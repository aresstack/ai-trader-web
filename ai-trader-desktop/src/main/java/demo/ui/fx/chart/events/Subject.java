package demo.ui.fx.chart.events;

import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.events.InstrumentLinks;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;

import java.util.function.Supplier;

/** Whose events belong into a chart: those of the share itself, and in the chart of a warrant those of what is behind it. */
final class Subject {
    private final Supplier<ProductLinks> links;

    Subject(Supplier<ProductLinks> links) {
        this.links = links;
    }

    Instrument of(Instrument charted) {
        Instrument behind = links.get().subject(charted);
        return behind == null ? charted : behind;
    }

    /** " von Lumoptic" where the chart shows a product and the event belongs to the company behind it; otherwise empty. */
    String named(Instrument charted) {
        Instrument behind = of(charted);
        return behind.id().equals(charted.id()) ? "" : " von " + behind.name();
    }

    /** The share the events are about; null while a product hides it, and for everything that is no share. */
    Instrument share(Instrument charted) {
        Instrument behind = of(charted);
        return InstrumentLinks.share(behind) && !behind.isin().isBlank() ? behind : null;
    }

    /** Whether it may still turn out to be about a share. */
    boolean open(Instrument charted) {
        return SecurityForm.of(of(charted)) == SecurityForm.DERIVATIVE;
    }

    boolean index(Instrument charted) {
        return of(charted).isIndex();
    }
}
