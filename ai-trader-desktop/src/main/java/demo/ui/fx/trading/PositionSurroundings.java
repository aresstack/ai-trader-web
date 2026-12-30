package demo.ui.fx.trading;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductMemory;
import com.aresstack.aitrader.application.product.ProductReminders;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trading.position.OwnPosition;
import com.aresstack.aitrader.application.trading.position.PositionWatch;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.research.ideas.IdeasDesk;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** What the watch over the positions asks from the other features of the program. Each of them may start later than it, or never. */
final class PositionSurroundings implements PositionWatch.Surroundings {
    private final ResearchServices services;

    PositionSurroundings(ResearchServices services) {
        this.services = services;
    }

    @Override public ProductLinks links() {
        return services.findOr(ProductLinks.class, ProductLinks.none());
    }

    @Override public Optional<ProductSituations> products() {
        return services.find(ProductSituations.class);
    }

    @Override public Optional<AlertDesk> alarms() {
        return services.find(AlertDesk.class);
    }

    @Override public Optional<UpcomingEvents> events() {
        return services.find(UpcomingEvents.class);
    }

    @Override public CurrencyRates rates() {
        return services.findOr(CurrencyRates.class, CurrencyRates.none());
    }

    @Override public ProductReminders reminders() {
        return services.find(ProductMemory.class).map(memory -> memory.current().reminders()).orElse(ProductReminders.USUAL);
    }

    @Override public Optional<PositionAdvice> advice(OwnPosition position) {
        IdeasDesk ideas = services.find(IdeasDesk.class).orElse(null);
        if (ideas == null) return Optional.empty();
        InstrumentRef held = InstrumentRef.of(position.instrument());
        return ideas.ideas().board().positions().stream().filter(advice -> about(advice.position(), position))
                .filter(advice -> ideas.holding(advice.position()).filter(held::sameInstrument).isPresent()).findFirst();
    }

    /** The same place: the depot of the bank, or the very practice account. */
    private static boolean about(HeldPosition advised, OwnPosition position) {
        return advised.practice() == position.practising() && (!advised.practice() || advised.depot().equals(position.account()));
    }

    @Override public Subscription onChange(Runnable listener) {
        List<AutoCloseable> all = new ArrayList<>();
        alarms().ifPresent(desk -> all.add(desk.onChange(listener)));
        events().ifPresent(events -> all.add(events.onChange(listener)));
        all.add(links().onChange(changed -> listener.run()));
        services.find(IdeasDesk.class).ifPresent(ideas -> {
            Runnable end = ideas.ideas().listen(listener);
            all.add(end::run);
        });
        return () -> all.forEach(PositionSurroundings::end);
    }

    private static void end(AutoCloseable following) {
        try {
            following.close();
        } catch (Exception closing) {
            // Nobody hears it any more either way.
        }
    }
}
