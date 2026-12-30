package demo.ui.fx.setup.access;

import com.aresstack.aitrader.application.port.AccessKeyVault;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.sources.DataSources;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.research.screener.FinvizAccessSettings;
import demo.ui.fx.setup.access.AccessState.Kind;
import demo.ui.fx.setup.access.KeePassAccess.Coupling;
import javafx.stage.Window;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Every access the program can use, in the order one sets them up: the login first, because KeePass keeps all keys,
 * then news and data, then the advisors. There is one of it in a running program, so every window that lacks an
 * access sees at once when it is there.
 */
public final class Accesses {
    /** Accesses that are set up together. */
    public record Group(String id, String title, List<Access> accesses) {
        public Group {
            accesses = List.copyOf(accesses);
        }
    }

    public static final String LOGIN = "login";
    public static final String DATA = "data";
    public static final String ADVISORS = "advisors";

    private static volatile Accesses running;

    private final KeePassAccess keePass;
    private final List<Group> groups;
    private final Executor worker;
    private final AtomicBoolean open = new AtomicBoolean();
    private final List<Runnable> opened = new CopyOnWriteArrayList<>();
    private volatile BiConsumer<Window, String> page = (owner, id) -> { };

    /** @param worker where everything runs that asks a provider or KeePass */
    public Accesses(KeePassAccess keePass, List<Group> groups, Executor worker) {
        this.keePass = keePass;
        this.groups = List.copyOf(groups);
        this.worker = worker;
        // Coupled or opened, KeePass may hold what was missing until now.
        keePass.observe(() -> {
            Kind kind = keePass.state().kind();
            if (kind == Kind.CHECKING || open.getAndSet(kind == Kind.WORKS) || kind != Kind.WORKS) return;
            for (Runnable listener : opened) listener.run();
            others();
        });
    }

    /** The accesses of the running program. */
    public static Accesses live(Coupling coupling, ConnectionController broker, MarketIntel intel, AccessKeyVault vault,
                                FinvizAccessSettings finviz, ModelSettings models, Executor worker) {
        KeePassAccess keePass = new KeePassAccess(coupling);
        return new Accesses(keePass, List.of(
                new Group(LOGIN, "Anmeldung", List.of(keePass, new BrokerAccess(broker, intel.sources()))),
                new Group(DATA, "Nachrichten und Daten", DataAccesses.live(intel.sources(), keePass, vault, intel.providers(),
                        intel.assignments(), finviz, intel::sourcesChanged)),
                new Group(ADVISORS, "Berater", List.of(new ModelAccess(models, ModelAccess.Services.outside()), new CreditAccess(models)))),
                worker);
    }

    /**
     * Invented accesses for the demo: the user's KeePass is not touched and no provider is asked.
     *
     * @param models the demo's own, see {@link DemoModels}
     */
    public static Accesses demo(ConnectionController broker, DataSources sources, ModelSettings models, Executor worker) {
        AtomicBoolean coupled = new AtomicBoolean(true);
        KeePassAccess keePass = new KeePassAccess(new Coupling(coupled::get, () -> {
            coupled.set(true);
            return List.of();
        }, List::of, () -> coupled.set(false)));
        return new Accesses(keePass, List.of(
                new Group(LOGIN, "Anmeldung", List.of(keePass, new BrokerAccess(broker, sources))),
                new Group(DATA, "Nachrichten und Daten", DataAccesses.demo(sources, keePass)),
                new Group(ADVISORS, "Berater", List.of(
                        // The advisors say themselves that nobody answers in the demo.
                        new ModelAccess(models, DemoModels.services()),
                        new DemoAccess(CreditAccess.offer(CreditAccess.ID), AccessState.of(Kind.MISSING), AccessState.of(Kind.WORKS).saying("noch 12,40 $"))))),
                worker);
    }

    /** The accesses of the running program, for a window that is built without the program's services. */
    public static Optional<Accesses> running() {
        return Optional.ofNullable(running);
    }

    /** @param accesses those of the program that starts now; null once it ends */
    public static void use(Accesses accesses) {
        running = accesses;
    }

    /** @param page shows the user the access with the given id where it is set up */
    public void openWith(BiConsumer<Window, String> page) {
        this.page = page;
    }

    /** Leads to where the access is set up, and comes back when the user is done there. */
    public void open(Window owner, String id) {
        page.accept(owner, id);
    }

    /** The safe that keeps the keys of all others. */
    public KeePassAccess keePass() {
        return keePass;
    }

    public List<Group> groups() {
        return groups;
    }

    public Stream<Access> all() {
        return groups.stream().flatMap(group -> group.accesses().stream());
    }

    public Optional<Access> find(String id) {
        return all().filter(access -> access.id().equals(id)).findFirst();
    }

    /** Where everything runs that asks a provider or KeePass. */
    public Executor worker() {
        return worker;
    }

    /** Called whenever KeePass can be used from now on, so that what could not be kept before is tried again. */
    public Subscription onOpen(Runnable listener) {
        opened.add(listener);
        return () -> opened.remove(listener);
    }

    /** Asks in the background for whatever is not known yet or may have come since, KeePass first. */
    public void look() {
        worker.execute(() -> {
            boolean before = open.get();
            keePass.look();
            // Found open just now, it has already set off the others.
            if (before || !open.get()) others();
        });
    }

    private void others() {
        all().filter(access -> access != keePass && access.offered()).forEach(access -> worker.execute(access::look));
    }
}
