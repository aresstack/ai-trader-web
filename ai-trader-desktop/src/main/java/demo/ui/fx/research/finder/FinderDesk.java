package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.Opinion;
import com.aresstack.aitrader.application.finder.Opinion.Level;
import com.aresstack.aitrader.application.finder.OpinionText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What the windows of the product search share: what the user expects of a share, so that the windows for warrants and
 * for certificates always speak of the same, the issuer, and what each window looks for. One for the whole program;
 * used on the FX thread.
 *
 * <p>Whoever goes on to the next share takes the sentence along, "rises by 10 % in three months"; a price belongs to
 * the share it was said for.
 */
public final class FinderDesk {
    private static final String TERM = "term", HORIZON = "term.horizon", KINDS = "kinds.", CRITERIA = "criteria.";

    private final DesktopContext context;
    private final FinderChoices choices;
    private final Clock clock;
    private final Map<String, Opinion> said = new HashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final ShareCloses closes;
    private Opinion habit;

    FinderDesk(DesktopContext context, FinderChoices choices, Clock clock) {
        this.context = context;
        this.choices = choices;
        this.clock = clock;
        closes = new ShareCloses(context, clock);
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

    /** Past closes for the small chart, read once for every share. */
    ShareCloses closes() {
        return closes;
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
        said.put(key(underlying), opinion);
        habit = new Opinion(opinion.view(), relative(opinion.target()), opinion.days(), relative(opinion.stop()), null, null);
        choices.put(TERM, opinion.days() == 0 ? "" : OpinionText.term(opinion.days(), today()));
        choices.put(HORIZON, profile().horizon().name());
        tell();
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
            choices.put(TERM, "");
            choices.put(HORIZON, profile().horizon().name());
        }
        tell();
    }

    private static String key(Instrument instrument) {
        return instrument.isin().isBlank() ? instrument.id() : instrument.isin();
    }

    // ── What is looked for ──────────────────────────────────────

    Kinds kinds(FinderKind window) {
        return Kinds.named(window, choices.get(KINDS + window.name(), ""));
    }

    void kinds(FinderKind window, Kinds kinds) {
        choices.put(KINDS + window.name(), kinds.id());
        tell();
    }

    /** Whether the window shows every criterion of the provider's finder instead of the search by expectation. */
    public boolean criteria(FinderKind window) {
        return Boolean.parseBoolean(choices.get(CRITERIA + window.name(), "false"));
    }

    public void criteria(FinderKind window, boolean shown) {
        choices.put(CRITERIA + window.name(), String.valueOf(shown));
    }

    /** The issuer all searches and suggestions look for; empty for all. */
    String issuer() {
        return products().usualIssuer();
    }

    void issuer(String name) {
        products().chooseIssuer(name);
        tell();
    }

    /** What the window asks for now; the kinds the user prefers come first. */
    Request request(Instrument underlying, Kinds kinds) {
        Opinion opinion = opinion(underlying);
        List<ProductFamily> families = new ArrayList<>(kinds.possible(opinion.view(), underlying.isIndex()));
        families.sort(Comparator.comparing(family -> family.product() != profile().preferred()));
        return new Request(underlying, opinion, "", families, issuer(), null);
    }

    // ── Telling the windows ─────────────────────────────────────

    /** Called on the FX thread whenever something a request consists of has changed. */
    Subscription onChange(Runnable listener) {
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
