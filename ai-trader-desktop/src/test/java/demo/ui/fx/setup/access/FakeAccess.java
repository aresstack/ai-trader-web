package demo.ui.fx.setup.access;

import demo.ui.fx.setup.access.AccessState.Kind;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** An access whose answer the test decides. */
public final class FakeAccess extends Access {
    public final AtomicInteger asked = new AtomicInteger();
    private volatile AccessState answer;
    private volatile Step step;
    private volatile boolean optional;

    public FakeAccess(String id, Kind first) {
        super(new Offer(id, "Quelle " + id, "zum Testen", "", "", List.of()));
        answer = AccessState.of(first);
    }

    /** From now on the provider answers this, and it is asked at once. */
    public void answers(AccessState next) {
        answer = next;
        check();
    }

    public void answers(Kind next) {
        answers(AccessState.of(next));
    }

    /** The next time it is asked, the provider answers this. */
    public void becomes(Kind next) {
        answer = AccessState.of(next);
    }

    /** Something helps that only has to be started. */
    public FakeAccess with(String name, Runnable start) {
        step = new Step(name, start);
        return this;
    }

    /** The user can do without it. */
    public FakeAccess optional() {
        optional = true;
        return this;
    }

    /** A program that knows this access only, and does everything at once. */
    public Accesses alone() {
        return new Accesses(new KeePassAccess(new TestVault().coupling()), List.of(new Accesses.Group("test", "Test", List.of(this))), Runnable::run);
    }

    @Override protected AccessState ask() {
        asked.incrementAndGet();
        return answer;
    }

    @Override public Optional<Step> step() {
        return Optional.ofNullable(step);
    }

    @Override public Optional<Consumer<Boolean>> choice() {
        return optional ? Optional.of(on -> answer = AccessState.of(on ? Kind.WORKS : Kind.OFF)) : Optional.empty();
    }
}
