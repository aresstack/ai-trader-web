package demo.ui.fx.setup.access;

import java.util.Optional;

/** An access of the demo that no other part of it knows: nothing is asked and nothing is kept; whatever is entered works. */
final class DemoAccess extends Access {
    private final AccessState entered;
    private volatile AccessState now;

    /**
     * @param first   the state at the start
     * @param entered the state once something was entered
     */
    DemoAccess(Offer offer, AccessState first, AccessState entered) {
        super(offer);
        this.now = first;
        this.entered = entered;
    }

    @Override protected AccessState known() {
        return now;
    }

    @Override protected AccessState ask() {
        return now;
    }

    @Override public Optional<Entry> entry() {
        return Optional.of(Entry.key(key -> now = entered));
    }
}
