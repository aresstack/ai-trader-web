package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.finder.FittingProducts.Gap;
import com.aresstack.aitrader.application.finder.FittingProducts.Limits;
import com.aresstack.aitrader.application.finder.FittingProducts.Picked;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.finder.Opinion;
import com.aresstack.aitrader.application.finder.Opinion.Level;
import com.aresstack.aitrader.application.finder.OpinionText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.derivative.UnderlyingLink;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * What the windows of the product search share: what the user expects of a share, so that the windows for warrants and
 * for certificates always speak of the same, the issuer, and what each window looks for. Two windows for warrants beside
 * each other are two searches, each with a {@link Voice} of its own. One for the whole program; used on the FX thread.
 *
 * <p>Whoever goes on to the next share takes the sentence along, "rises by 10 % in three months"; a price belongs to
 * the share it was said for.
 */
public final class FinderDesk {
    /** What the windows show of all this, by its name there; it comes back with {@link #rehearse} and need not be set again. */
    public static final Set<String> SETTINGS = Set.of("Ich erwarte: Die Aktie", "Kursziel", "Kursziel in", "Bis wann", "Stopp", "Stopp in", "Produktart", "Emittent");
    private static final String TERM = "term", HORIZON = "term.horizon", KINDS = "kinds.", LIST = "list.";
    /** Answers that are there at once when the user comes back to a share. */
    private static final int REMEMBERED = 60;
    /** The kinds that are suggested beside each other: ways as different as possible to put money on the same expectation, the easiest to grasp first. */
    private static final List<ProductFamily> VARIED = List.of(ProductFamily.WARRANT, ProductFamily.KNOCK_OUT, ProductFamily.DISCOUNT, ProductFamily.DISCOUNT_WARRANT, ProductFamily.BONUS, ProductFamily.FACTOR);
    /** Every kind is one more question to the provider. */
    private static final int MOST_KINDS = 4;

    private final DesktopContext context;
    private final FinderChoices choices;
    private final Clock clock;
    private final Map<String, Opinion> said = new HashMap<>();
    /** Currency of the levels somebody else has said for a share, until the search has turned them into its own. */
    private final Map<String, String> currencies = new HashMap<>();
    private final Map<String, Errand> errands = new HashMap<>();
    /** What was opened from elsewhere, until the tab for it is there. */
    private final Map<FinderKind, Search> arriving = new EnumMap<>(FinderKind.class);
    /** The last tab each kind of window got for such a search. */
    private final Map<FinderKind, Place> places = new EnumMap<>(FinderKind.class);
    /** The search windows by their id: told when a search was opened for the tab they show already. */
    private final Map<String, Runnable> windows = new HashMap<>();
    private final Map<String, List<Held>> held = new HashMap<>();
    private final Map<String, Map<FinderKind, Held>> looked = new HashMap<>();
    private final Map<String, FinderOption> names = new HashMap<>();
    private final Map<Asked, Result> answers = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Asked, Result> eldest) {
            return size() > REMEMBERED;
        }
    };
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>(), onlookers = new CopyOnWriteArrayList<>();
    private final List<Voice> voices = new ArrayList<>();
    private final SharePast past;
    private Opinion habit;

    /**
     * What a search that was started elsewhere asks for beyond the expectation.
     *
     * @param replaced the product somebody wants to give up; null when it is about none
     * @param kinds    what its window looks for, until the user chooses something else; null for what he chose last
     */
    record Errand(FinderKind window, InstrumentRef replaced, Limits limits, Kinds kinds) {
        /** "nach 18.09.26, Hebel bis 8": what is left out because of it; empty when nothing is. */
        String text() {
            List<String> parts = new ArrayList<>();
            if (limits.endsAfter() != null) parts.add("nach " + OpinionText.shortDay(limits.endsAfter()));
            if (limits.highestLeverage() != null) parts.add("Hebel bis " + AlertText.number(BigDecimal.valueOf(limits.highestLeverage())));
            if (limits.barrierDistance() != null) parts.add("Schwelle ab " + AlertText.percent(limits.barrierDistance() * 100) + " weg");
            return String.join(", ", parts);
        }
    }

    /**
     * What is looked for in one tab.
     *
     * @param share null for a tab that has none
     * @param kinds what the user chose there last, by its id; what the search was opened for stands in the errand
     */
    record Search(Instrument share, Opinion opinion, String currency, Errand errand, String kinds) {
    }

    /** A tab that was opened for a search. */
    private record Place(String panelId, String tab, Search search) {
        /** Whether this is the same question again and the tab still about its share. */
        boolean fits(Search next, FxWorkspace workspace) {
            return next.share().sameAs(search.share()) && Objects.equals(next.errand().replaced(), search.errand().replaced())
                    && workspace.state().panel(panelId).flatMap(window -> window.tab(tab)).isPresent() && workspace.instrumentOf(panelId, tab).filter(next.share()::sameAs).isPresent();
        }
    }

    FinderDesk(DesktopContext context, FinderChoices choices, Clock clock) {
        this.context = context;
        this.choices = choices;
        this.clock = clock;
        past = new SharePast(context, clock);
        habit = Opinion.usual(View.RISES).withDays(keptDays());
        context.research().find(TraderProfiles.class).ifPresent(profiles -> profiles.onChange(profile -> later(this::profileChanged)));
    }

    DesktopContext context() {
        return context;
    }

    Clock clock() {
        return clock;
    }

    LocalDate today() {
        return LocalDate.now(clock);
    }

    FittingProducts products() {
        return context.research().findOr(FittingProducts.class, FittingProducts.none());
    }

    ProductLinks links() {
        return context.research().findOr(ProductLinks.class, ProductLinks.none());
    }

    /** Closes and usual fluctuation, read once for every share. */
    SharePast past() {
        return past;
    }

    /** What a security is about: the share behind a product, otherwise the security itself. */
    public Instrument underlying(Instrument instrument) {
        return links().subject(instrument);
    }

    TraderProfile profile() {
        return context.research().find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard);
    }

    // ── What the user expects ───────────────────────────────────

    /** What the user said about this share, otherwise the sentence as it was left for the share before. */
    Opinion opinion(Instrument underlying) {
        return said.getOrDefault(key(underlying), habit);
    }

    void say(Instrument underlying, Opinion opinion) {
        if (opinion.equals(opinion(underlying))) return;
        for (Voice voice : voices) voice.hear(null);
        currencies.remove(key(underlying));
        said.put(key(underlying), opinion);
        habit = carried(opinion);
        choices.put(TERM, opinion.days() == 0 ? "" : OpinionText.term(opinion.days(), today()));
        choices.put(HORIZON, profile().horizon().name());
        tell();
    }

    /** The sentence as it goes along to the next share. */
    private static Opinion carried(Opinion opinion) {
        return new Opinion(opinion.view(), relative(opinion.target()), opinion.days(), relative(opinion.stop()), null, null);
    }

    /** A price says nothing about the next share, a distance does. */
    private static Level relative(Level level) {
        return level == null || level.price() != null ? null : level;
    }

    /** The time chosen last, unless the user has said something else in "Mein Handel" since then. */
    private int keptDays() {
        String term = choices.get(TERM, "");
        if (term.isEmpty() || !profile().horizon().name().equals(choices.get(HORIZON, ""))) return 0;
        try {
            return OpinionText.days(term, today());
        } catch (IllegalArgumentException past) {
            return 0;
        }
    }

    private void profileChanged() {
        if (!profile().horizon().name().equals(choices.get(HORIZON, profile().horizon().name()))) {
            habit = habit.withDays(0);
            said.replaceAll((share, opinion) -> opinion.withDays(0));
            for (Voice voice : voices) voice.usualDays();
            choices.put(TERM, "");
            choices.put(HORIZON, profile().horizon().name());
        }
        tell();
    }

    private static String key(Instrument instrument) {
        return instrument.isin().isBlank() ? instrument.id() : instrument.isin();
    }

    // ── Opened from elsewhere ───────────────────────────────────

    /**
     * Opens the window with this search filled in, e.g. for "Mehr" below a suggestion. Everything can be changed there;
     * limits stand beside the expectation and can be taken away. Call it on the FX thread.
     */
    public void open(Request request) {
        open(request, null);
    }

    /** The products on a security as the user last looked for them, for one of these products those on its share. */
    public void open(Instrument security) {
        Instrument share = underlying(security);
        open(Request.of(share, opinion(share)));
    }

    /** Where the user looks for what he usually trades. */
    PanelKind usual() {
        return window(List.of()) == FinderKind.WARRANTS ? PanelKind.WARRANTS : PanelKind.CERTIFICATES;
    }

    /** The same for somebody who holds a product and looks for another one instead, e.g. with a later end. */
    public void open(Request request, InstrumentRef replaced) {
        FinderKind window = window(request.families());
        if (request.issuer() != null) products().chooseIssuer(request.issuer());
        Errand errand = new Errand(window, replaced, request.limits(), Kinds.covering(request.families()).orElse(null));
        Search search = new Search(request.underlying(), request.opinion(), request.currency(), errand, choices.get(KINDS + window.name(), ""));
        context.research().find(ActiveDesk.class).ifPresent(front -> bring(front.get(), window, search));
    }

    /** What the user looks at stays as it is: a window that is open gets one more tab. Whoever asks the same again finds himself in that tab. */
    private void bring(FxWorkspace workspace, FinderKind window, Search search) {
        PanelKind kind = window == FinderKind.WARRANTS ? PanelKind.WARRANTS : PanelKind.CERTIFICATES;
        Place last = places.get(window);
        arriving.put(window, search);
        if (last != null && last.fits(search, workspace)) {
            boolean shown = last.tab().equals(workspace.state().panel(last.panelId()).orElseThrow().tab());
            if (shown) Optional.ofNullable(windows.get(last.panelId())).ifPresent(Runnable::run);
            else workspace.execute(new WorkspaceCommand.ShowTab(last.panelId(), last.tab()));
            forward(workspace, last.panelId());
            return;
        }
        PanelState open = workspace.state().fromBackToFront().stream().filter(panel -> panel.kind() == kind).reduce((back, front) -> front).orElse(null);
        WorkspaceCommand command = open == null ? WorkspaceCommand.OpenInstrumentPanel.of(kind, search.share(), null) : new WorkspaceCommand.OpenTab(open.panelId(), search.share(), null);
        workspace.execute(command).thenAccept(result -> later(() -> {
            if (!result.ok()) {
                arriving.remove(window, search);
                return;
            }
            String panelId = open == null ? result.reference() : open.panelId();
            workspace.state().panel(panelId).ifPresent(panel -> places.put(window, new Place(panelId, open == null ? panel.tab() : result.reference(), search)));
        }));
        if (open != null) forward(workspace, open.panelId());
    }

    private static void forward(FxWorkspace workspace, String panelId) {
        workspace.execute(workspace.state().inCenter(panelId) ? new WorkspaceCommand.FocusPanel(panelId) : new WorkspaceCommand.ShowTool(panelId, true));
    }

    /** A window of the search is there. @param listener called on the FX thread when a search was opened for the tab that is in front */
    public Subscription window(String panelId, Runnable listener) {
        windows.put(panelId, listener);
        return () -> windows.remove(panelId);
    }

    /** What a tab that has just come to the front was opened for, if it was opened for a search on this share; it is told once. */
    Optional<Search> arrived(FinderKind window, Instrument underlying) {
        Search search = arriving.get(window);
        if (search == null || !search.share().sameAs(underlying)) return Optional.empty();
        arriving.remove(window);
        return Optional.of(search);
    }

    /** A tab goes to another window; whoever asks again for what it was opened for finds it there. */
    public void moved(FinderKind window, String fromPanelId, String tab, String toPanelId, String name) {
        places.computeIfPresent(window, (kind, place) -> place.panelId().equals(fromPanelId) && place.tab().equals(tab) ? new Place(toPanelId, name, place.search()) : place);
    }

    // ── Several windows ─────────────────────────────────────────

    /**
     * What the user says and looks for in one window. The windows for warrants and for certificates speak of the same, by
     * whichever of them he has said it. Two of the same kind beside each other are two searches: as soon as something is
     * said or chosen in one of them, the other keeps what it is about. Everybody else, such as the comparison, goes by the
     * one he has worked in last.
     */
    final class Voice implements AutoCloseable {
        private final FinderKind window;
        private final String perspective;
        private Instrument share;
        /** What is looked for here while others go by something else; null while it is what was said last. */
        private Search own;

        private Voice(FinderKind window, String perspective) {
            this.window = window;
            this.perspective = perspective;
        }

        /** The window is about this share now, null for none. What it looks for goes along, unless something was said about the share already. */
        void follow(Instrument next) {
            share = next;
            if (own == null || same(own.share(), next)) return;
            Opinion along = own.opinion() == null ? habit : carried(own.opinion());
            own = next == null ? new Search(null, own.opinion(), "", null, own.kinds())
                    : new Search(next, said.getOrDefault(key(next), along), currencies.getOrDefault(key(next), ""), FinderDesk.this.errand(next), own.kinds());
        }

        private boolean apart() {
            return own != null && same(own.share(), share);
        }

        Opinion opinion() {
            return apart() ? own.opinion() : FinderDesk.this.opinion(share);
        }

        void say(Opinion opinion) {
            if (opinion.equals(opinion())) return;
            speak();
            FinderDesk.this.say(share, opinion);
        }

        /** What the search is limited to; null for an ordinary one. */
        Errand errand() {
            return share == null ? null : apart() ? own.errand() : FinderDesk.this.errand(share);
        }

        void endErrand() {
            speak();
            FinderDesk.this.endErrand(share);
        }

        Kinds kinds() {
            Errand errand = errand();
            return errand != null && errand.kinds() != null && errand.window() == window ? errand.kinds()
                    : Kinds.named(window, own == null ? choices.get(KINDS + window.name(), "") : own.kinds());
        }

        void kinds(Kinds kinds) {
            speak();
            FinderDesk.this.kinds(window, share, kinds);
        }

        /** What was said in another currency is known in that of the share by now, see {@link FinderDesk#settle}. */
        void settle(Expectation expectation) {
            if (!apart()) FinderDesk.this.settle(share, expectation);
            else if (!own.currency().isEmpty()) own = new Search(share, known(own.opinion(), expectation), "", own.errand(), own.kinds());
        }

        /** What the window asks for now. */
        Request request() {
            return request(opinion());
        }

        Request request(Opinion opinion) {
            return FinderDesk.this.request(share, opinion, apart() ? own.currency() : currencies.getOrDefault(key(share), ""), errand(), kinds());
        }

        /** The user works in this window: everybody goes by what is said here. */
        void lead() {
            if (own == null) return;
            speak();
            tell();
        }

        /** What the user looks at here, see {@link FinderDesk#look}. */
        void look(FittingProduct product, int slot) {
            if (own == null) FinderDesk.this.look(window, share, product, slot);
        }

        /** What is looked for here now, for a tab that goes behind another one. */
        Search search() {
            return apart() || share == null && own != null ? own : FinderDesk.this.search(window, share);
        }

        /** A tab is in front again and goes on with its search; about another share only what kinds it looks for. */
        void resume(Search search, Instrument underlying) {
            own = null;
            tellOthers();
            share = underlying;
            FinderDesk.this.resume(window, search, underlying);
            tell();
        }

        /** What is looked for here is what everybody goes by from now on, except for the windows beside this one that are a search of their own. */
        private void speak() {
            tellOthers();
            Search mine = own;
            own = null;
            if (mine != null) FinderDesk.this.resume(window, mine, share);
        }

        private void tellOthers() {
            for (Voice other : voices) if (other != this) other.hear(this);
        }

        /** Something is said or chosen elsewhere. @param speaker null for none of the search windows */
        private void hear(Voice speaker) {
            if (speaker != null && beside(speaker)) {
                if (own == null) own = search();
            } else if (own != null && voices.stream().noneMatch(each -> each != this && beside(each))) {
                // The only one of its kind has nothing to be told from any more.
                choices.put(KINDS + window.name(), own.kinds());
                own = null;
            }
        }

        private boolean beside(Voice other) {
            return other.window == window && other.perspective.equals(perspective);
        }

        private void usualDays() {
            if (own != null && own.opinion() != null) own = new Search(own.share(), own.opinion().withDays(0), own.currency(), own.errand(), own.kinds());
        }

        @Override public void close() {
            voices.remove(this);
        }
    }

    /** For a new window of the search. @param perspective the windows in it are seen beside each other */
    Voice voice(FinderKind window, String perspective) {
        Voice voice = new Voice(window, perspective);
        voices.add(voice);
        return voice;
    }

    private static boolean same(Instrument one, Instrument other) {
        return one == null || other == null ? one == other : one.sameAs(other);
    }

    private Search search(FinderKind window, Instrument underlying) {
        String kinds = choices.get(KINDS + window.name(), "");
        return underlying == null ? new Search(null, null, "", null, kinds)
                : new Search(underlying, opinion(underlying), currencies.getOrDefault(key(underlying), ""), errand(underlying), kinds);
    }

    private void resume(FinderKind window, Search search, Instrument underlying) {
        choices.put(KINDS + window.name(), search.kinds());
        if (search.share() == null || underlying == null || !search.share().sameAs(underlying)) return;
        String share = key(underlying);
        if (!search.opinion().equals(opinion(underlying))) said.put(share, search.opinion());
        put(currencies, share, search.currency().isEmpty() ? null : search.currency());
        put(errands, share, search.errand());
    }

    private static <T> void put(Map<String, T> values, String share, T value) {
        if (value == null) values.remove(share);
        else values.put(share, value);
    }

    /** Where these kinds are at home; for several of both or none what the user trades decides. */
    private FinderKind window(List<ProductFamily> families) {
        List<FinderKind> homes = families.stream().flatMap(family -> family.finder().stream()).distinct().toList();
        if (homes.size() == 1) return homes.getFirst();
        return switch (profile().preferred()) {
            case KNOCK_OUT, CERTIFICATE -> FinderKind.CERTIFICATES;
            default -> FinderKind.WARRANTS;
        };
    }

    /** What the search on this share is limited to; null for an ordinary one. */
    Errand errand(Instrument underlying) {
        return errands.get(key(underlying));
    }

    /** From now on everything of that kind is shown again. */
    void endErrand(Instrument underlying) {
        if (errands.computeIfPresent(key(underlying), (share, errand) -> new Errand(errand.window(), null, Limits.NONE, errand.kinds())) != null) tell();
    }

    /** What was said in another currency is known in that of the share by now; the search need not be asked again. */
    void settle(Instrument underlying, Expectation expectation) {
        if (currencies.getOrDefault(key(underlying), "").isEmpty()) return;
        currencies.remove(key(underlying));
        said.put(key(underlying), known(opinion(underlying), expectation));
    }

    private static Opinion known(Opinion opinion, Expectation expectation) {
        return new Opinion(opinion.view(), opinion.target() == null || opinion.target().price() == null ? opinion.target() : Level.at(expectation.target()), opinion.days(),
                opinion.stop() == null || opinion.stop().price() == null ? opinion.stop() : Level.at(expectation.stop()), opinion.stake(), opinion.maxLoss());
    }

    // ── What is looked for ──────────────────────────────────────

    /** What the window looks for on this share: what it was opened for, otherwise what the user chose last. */
    Kinds kinds(FinderKind window, Instrument underlying) {
        Errand errand = underlying == null ? null : errand(underlying);
        return errand != null && errand.kinds() != null && errand.window() == window ? errand.kinds() : Kinds.named(window, choices.get(KINDS + window.name(), ""));
    }

    void kinds(FinderKind window, Instrument underlying, Kinds kinds) {
        choices.put(KINDS + window.name(), kinds.id());
        if (underlying != null) errands.computeIfPresent(key(underlying), (share, errand) -> errand.window() == window ? new Errand(window, errand.replaced(), errand.limits(), null) : errand);
        tell();
    }

    /**
     * Whether the window begins with all products and the provider's filters instead of the suggestions. It does until the
     * user turns to the suggestions; whoever shows the search begins with them.
     */
    public boolean criteria(FinderKind window) {
        return Boolean.parseBoolean(choices.get(LIST + window.name(), String.valueOf(!rehearsed())));
    }

    public void criteria(FinderKind window, boolean shown) {
        choices.put(LIST + window.name(), String.valueOf(shown));
    }

    /** Whether somebody shows the search at the moment, see {@link #rehearse}. */
    public boolean rehearsed() {
        return choices.isShown();
    }

    /** What was set last among all criteria of the provider. */
    CriteriaMemory memory(FinderKind window) {
        return new CriteriaMemory(choices, window);
    }

    /** What the provider calls the share; null as long as nobody has found out. */
    FinderOption named(FinderKind window, Instrument underlying) {
        return names.get(window + "/" + key(underlying));
    }

    /** From now on both windows and every tab know what the provider calls it. */
    void named(FinderKind window, Instrument underlying, FinderOption name) {
        names.put(window + "/" + key(underlying), name);
    }

    /** The issuer all searches and suggestions look for; empty for all. */
    String issuer() {
        return products().usualIssuer();
    }

    /** The same for a form of the provider: his name, or still the provider's own key for him. */
    String issuerInForms() {
        return choices.issuer();
    }

    void issuer(String name) {
        products().chooseIssuer(name);
        tell();
    }

    /** What to ask for by what was said last. */
    Request request(Instrument underlying, Kinds kinds) {
        return request(underlying, opinion(underlying), currencies.getOrDefault(key(underlying), ""), errand(underlying), kinds);
    }

    /** The kinds the user prefers come first. */
    private Request request(Instrument underlying, Opinion opinion, String currency, Errand errand, Kinds kinds) {
        List<ProductFamily> families = new ArrayList<>(kinds.possible(opinion.view(), underlying.isIndex()));
        families.sort(Comparator.comparing(family -> family.product() != profile().preferred()));
        return new Request(underlying, opinion, currency, families, issuer(), errand == null ? null : errand.limits());
    }

    /** Everything an answer depends on besides the prices. */
    private record Asked(String share, Opinion opinion, String currency, List<ProductFamily> families, String issuer, Limits limits, TraderProfile profile) {
    }

    private Asked asked(Request request) {
        return new Asked(key(request.underlying()), request.opinion(), request.currency(), request.families(), request.issuer(), request.limits(), profile());
    }

    /** What the search found is kept with its time, for whoever goes on to another share and comes back. */
    void remember(Request request, Result answer) {
        answers.put(asked(request), answer);
    }

    /** The last answer to this question, however old it is. */
    Optional<Result> remembered(Request request) {
        return Optional.ofNullable(answers.get(asked(request)));
    }

    /** The newest answer to what the user expects of this share now, whatever kinds of products it was about. */
    Optional<Result> lately(Instrument underlying) {
        String share = key(underlying), currency = currencies.getOrDefault(share, "");
        Opinion opinion = opinion(underlying);
        TraderProfile profile = profile();
        return answers.entrySet().stream()
                .filter(each -> each.getKey().share().equals(share) && each.getKey().opinion().equals(opinion) && each.getKey().currency().equals(currency) && each.getKey().profile().equals(profile))
                .map(Map.Entry::getValue).filter(answer -> answer.at() != null).max(Comparator.comparing(Result::at));
    }

    // ── Looked at beside each other ─────────────────────────────

    /** A product that stays in the picture of its share whatever else the user looks at, always in the same colour. */
    record Held(FittingProduct product, int slot) {
        String key() {
            return product.product().key();
        }
    }

    /** So many products can stay; the chosen one comes on top of them. */
    static final int MOST_HELD = Compared.SLOTS - 1;

    /** What the user keeps in the picture of this share, in both windows, in the order he took it in. */
    List<Held> held(Instrument underlying) {
        return underlying == null ? List.of() : held.getOrDefault(key(underlying), List.of());
    }

    boolean roomToHold(Instrument underlying) {
        return held(underlying).size() < MOST_HELD;
    }

    void hold(Instrument underlying, FittingProduct product, int slot) {
        hold(underlying, List.of(new Held(product, slot)));
    }

    /** The same for several at once, as many as there is room for. */
    void hold(Instrument underlying, List<Held> more) {
        List<Held> all = new ArrayList<>(held(underlying));
        for (Held next : more) if (all.size() < MOST_HELD && all.stream().noneMatch(each -> each.key().equals(next.key()))) all.add(next);
        if (all.size() == held(underlying).size()) return;
        held.put(key(underlying), List.copyOf(all));
        tell();
    }

    void letGo(Instrument underlying, String product) {
        List<Held> rest = held(underlying).stream().filter(each -> !each.key().equals(product)).toList();
        if (rest.size() == held(underlying).size()) return;
        held.put(key(underlying), rest);
        tell();
    }

    /** Keeps exactly these in the picture, in this order. */
    private void holdOnly(Instrument underlying, List<FittingProduct> products) {
        List<Held> next = new ArrayList<>();
        for (FittingProduct product : products) next.add(new Held(product, next.size()));
        held.put(key(underlying), List.copyOf(next));
        tell();
    }

    /** What the user looks at in a search window now. The comparison shows it beside what he keeps. */
    void look(FinderKind window, Instrument underlying, FittingProduct product, int slot) {
        Held next = new Held(product, slot);
        if (next.equals(looked.computeIfAbsent(key(underlying), share -> new EnumMap<>(FinderKind.class)).put(window, next))) return;
        List.copyOf(onlookers).forEach(Runnable::run);
    }

    /** The products the user looks at on this share, at most one in each kind of window. */
    List<Held> looked(Instrument underlying) {
        return underlying == null ? List.of() : List.copyOf(looked.getOrDefault(key(underlying), Map.of()).values());
    }

    /** Called on the FX thread whenever the user looks at something else in one of the search windows. */
    Subscription onLook(Runnable listener) {
        onlookers.add(listener);
        return () -> onlookers.remove(listener);
    }

    /** The first colour nothing in the picture has; {@code taken} is one more that is in use, negative for none. */
    int freeSlot(Instrument underlying, int taken) {
        for (int slot = 0; slot < Compared.SLOTS; slot++) {
            int wanted = slot;
            if (slot != taken && held(underlying).stream().noneMatch(each -> each.slot() == wanted)) return slot;
        }
        return Compared.SLOTS - 1;
    }

    // ── Side by side in a table ─────────────────────────────────

    /** The window that shows the products of the picture beside each other with all their figures. One that is about the share comes to the front. */
    void compare(FxWorkspace workspace, Instrument underlying) {
        if (underlying == null) return;
        workspace.state().fromBackToFront().stream().filter(panel -> panel.kind() == PanelKind.PRODUCT_COMPARISON)
                .filter(panel -> workspace.selection(panel.selectionGroup()).filter(shown -> underlying(shown.instrument()).sameAs(underlying)).isPresent()).reduce((back, front) -> front)
                .ifPresentOrElse(panel -> forward(workspace, panel.panelId()), () -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.PRODUCT_COMPARISON, underlying, null)));
    }

    /**
     * The same for rows of the provider's own list. Several take the place of what was compared before, a single one
     * joins it. Their figures are worked out first, with the prices of this moment.
     *
     * @param at  when the list was read
     * @param say shows a sentence when something cannot be compared
     */
    void compare(FxWorkspace workspace, FinderKind window, Instrument underlying, List<DerivativeHit> hits, Instant at, Consumer<String> say) {
        DerivativeAnalysis analysis = context.trading().derivatives();
        Request request = suggestions(underlying);
        context.worker().execute(() -> {
            Result valued;
            try {
                valued = products().value(request, hits.stream().limit(Compared.SLOTS)
                        .flatMap(hit -> analysis.terms(window, hit).map(terms -> Picked.of(hit, UnderlyingLink.attach(terms, underlying), at)).stream()).toList());
            } catch (RuntimeException unanswered) {
                later(() -> say.accept(unanswered.getMessage() == null ? "Der Broker hat nicht geantwortet." : unanswered.getMessage()));
                return;
            }
            later(() -> {
                List<FittingProduct> found = valued.all();
                String reason = !valued.message().isEmpty() ? valued.message() : valued.gaps().stream().map(Gap::reason).findFirst().orElse("Lässt sich mit den bekannten Angaben nicht berechnen.");
                say.accept(found.size() == Math.min(hits.size(), Compared.SLOTS) ? "" : reason);
                if (found.isEmpty()) return;
                if (hits.size() > 1) holdOnly(underlying, found.stream().limit(MOST_HELD).toList());
                FittingProduct last = found.getLast();
                if (hits.size() > 1 ? found.size() > MOST_HELD : !roomToHold(underlying)) look(window, underlying, last, freeSlot(underlying, -1));
                else hold(underlying, last, freeSlot(underlying, -1));
                compare(workspace, underlying);
            });
        });
    }

    /** Puts products somebody has found elsewhere beside each other, for what is expected in the request. Call it on the FX thread. */
    public void compare(Request request, List<FittingProduct> products) {
        // Whoever said nothing of their own compares for what the user expects.
        if (!request.opinion().equals(Opinion.usual(request.view())) || request.view() != opinion(request.underlying()).view()) say(request.underlying(), request.opinion());
        holdOnly(request.underlying(), products.stream().limit(MOST_HELD).toList());
        context.research().find(ActiveDesk.class).ifPresent(front -> compare(front.get(), request.underlying()));
    }

    /** What is looked for to have something to compare with: the kinds the user trades, or successors for what he wants to give up. */
    Request suggestions(Instrument underlying) {
        Opinion opinion = opinion(underlying);
        Errand errand = errand(underlying);
        if (errand != null && errand.kinds() != null && (errand.replaced() != null || !Limits.NONE.equals(errand.limits()))) return request(underlying, errand.kinds());
        List<ProductFamily> possible = VARIED.stream().filter(family -> family.refusal(opinion.view(), underlying.isIndex()).isEmpty()).toList(),
                traded = possible.stream().filter(family -> profile().products().contains(family.product())).toList(), families = new ArrayList<>(traded.isEmpty() ? possible : traded);
        // One of the kind the user buys most stands first, then one of each other kind.
        families.stream().filter(family -> family.product() == profile().preferred()).findFirst().ifPresent(usual -> {
            families.remove(usual);
            families.addFirst(usual);
        });
        return new Request(underlying, opinion, currencies.getOrDefault(key(underlying), ""), families.stream().limit(MOST_KINDS).toList(), issuer(), null);
    }

    // ── Shown to the user ───────────────────────────────────────

    /** All that is said, looked for and kept in the picture. @param chosen null for the choices that are kept on disk */
    private record Talk(Map<String, Opinion> said, Map<String, String> currencies, Map<String, Errand> errands, Map<Voice, Search> apart, Map<String, List<Held>> held,
                        Map<String, Map<FinderKind, Held>> looked, Opinion habit, Map<String, String> chosen) {
    }

    /**
     * Lets somebody show the search, e.g. a lesson, without touching what the user has said and chosen: whatever is
     * said and chosen from now on applies until the returned step is run, and is never written down. Running it brings
     * the user's own back; running it once more goes on with what was shown.
     *
     * @param afresh whether it begins as on the first day; otherwise with what the user has said
     */
    public Runnable rehearse(boolean afresh) {
        Talk[] other = {turnTo(afresh ? new Talk(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Opinion.usual(View.RISES), Map.of()) : talk(withoutViews(choices.all())))};
        return () -> other[0] = turnTo(other[0]);
    }

    /** What is shown of the search are the suggestions, whichever view the user has chosen. */
    private static Map<String, String> withoutViews(Map<String, String> chosen) {
        Map<String, String> others = new HashMap<>(chosen);
        others.keySet().removeIf(key -> key.startsWith(LIST));
        return others;
    }

    private Talk talk(Map<String, String> chosen) {
        Map<String, Map<FinderKind, Held>> seen = new HashMap<>();
        looked.forEach((share, windows) -> seen.put(share, new EnumMap<>(windows)));
        Map<Voice, Search> apart = new HashMap<>();
        for (Voice voice : voices) if (voice.own != null) apart.put(voice, voice.own);
        return new Talk(Map.copyOf(said), Map.copyOf(currencies), Map.copyOf(errands), apart, Map.copyOf(held), seen, habit, chosen);
    }

    /** @return what applied until now */
    private Talk turnTo(Talk next) {
        Talk before = talk(choices.show(next.chosen()));
        said.clear();
        said.putAll(next.said());
        currencies.clear();
        currencies.putAll(next.currencies());
        errands.clear();
        errands.putAll(next.errands());
        for (Voice voice : voices) voice.own = next.apart().get(voice);
        held.clear();
        held.putAll(next.held());
        looked.clear();
        looked.putAll(next.looked());
        arriving.clear();
        habit = next.habit();
        tell();
        return before;
    }

    // ── Telling the windows ─────────────────────────────────────

    /** Called on the FX thread whenever something a request consists of has changed. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void tell() {
        listeners.forEach(Runnable::run);
    }

    private static void later(Runnable run) {
        if (Platform.isFxApplicationThread()) run.run();
        else Platform.runLater(run);
    }
}
