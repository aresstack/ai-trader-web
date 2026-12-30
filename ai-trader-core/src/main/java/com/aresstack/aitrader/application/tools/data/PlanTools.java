package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.ideas.MarketDays;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.trader.PositionSize;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanSize;
import com.aresstack.aitrader.application.trading.plan.PlanSizing;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.ExitSignal;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The user's trade plans for an advisor: read them and fill one in together with the user. A change adds a version and
 * overwrites nothing. A plan is written down here, never bought: nothing in this class reaches an order, and only the
 * user declares a plan refuted or finished.
 */
public final class PlanTools {
    private static final int MOST = 30;
    private static final int LONGEST_HOLDING = 750;
    private static final Duration PATIENCE = Duration.ofSeconds(8);

    private final NamedSecurities securities;
    private final LivePrices prices;
    private final TradingDesk desk;
    private final Supplier<TraderProfile> profile;
    private final Supplier<CurrencyRates> rates;
    private final Supplier<ProductLinks> links;
    private final Function<Instrument, Optional<ProductSituation>> products;
    private final Clock clock;
    private final ZoneId zone;

    /** @param products how a warrant, knock-out or certificate stands now; may wait for its prices */
    public PlanTools(NamedSecurities securities, MarketOverview market, ListingPreference preference, TradingDesk desk, Supplier<TraderProfile> profile,
                     Supplier<CurrencyRates> rates, Supplier<ProductLinks> links, Function<Instrument, Optional<ProductSituation>> products, Clock clock, ZoneId zone) {
        this.securities = securities;
        this.prices = new LivePrices(market, preference);
        this.desk = desk;
        this.profile = profile;
        this.rates = rates;
        this.links = links;
        this.products = products;
        this.clock = clock;
        this.zone = zone;
    }

    public void register(DeskToolbox toolbox) {
        toolbox.topic(ToolTopic.of("plan", "the user's trade plans: write one down together, with entry, stop, target, warrant and the number of "
                        + "pieces that follows from the user's risk",
                "Will der Nutzer etwas kaufen, haltet die Idee zusammen in einem Handelsplan fest: Frag nach, was ihm wichtig ist, und "
                        + "schreib mit plan_write Idee, Einstieg, Stopp, Ziel und Schein auf; die Stückzahl kommt aus seinem Risiko. "
                        + "plan_list und plan_read lesen, was es schon gibt.",
                "handelsplan", "plan", "pläne", "kaufen", "kauf", "einsteigen", "einstieg", "stopp", "stop", "kursziel", "stückzahl", "wie viele stück",
                "positionsgröße", "gewinn mitnehmen", "verlust begrenzen", "absichern"));
        toolbox.register(DeskTool.of("plan_list",
                "The user's trade plans, the one changed last first: security, idea, state, entry, stop, target, pieces, product, last day.",
                arguments -> DeskToolResult.text(list())));
        toolbox.register(new DeskTool("plan_read",
                "One trade plan completely: idea, what speaks against it, entry, stop and target with the price now, pieces, the warrant with what it "
                        + "still needs, the position in the depot and how the plan changed.",
                List.of(new DeskTool.Parameter("plan", "Its number, or name, WKN or ISIN of its security.", DeskTool.Kind.TEXT, true)),
                arguments -> DeskToolResult.text(read(ToolArguments.of(arguments).text("plan")))));
        toolbox.register(new DeskTool("plan_write",
                "Write down a trade plan with the user, or change one; the window Handelsplan shows it at once. Only what the user agreed to. It buys "
                        + "nothing. Leave out what stays or is not known yet. Prices are always those of the share or index, also when a warrant is "
                        + "bought. The number of pieces is worked out from what the user is ready to lose.",
                List.of(parameter("plan", "Number or security of the plan to change; left out for a new one.", DeskTool.Kind.TEXT),
                        parameter("security", "For a new plan: name, WKN, ISIN or US symbol of the share or index.", DeskTool.Kind.TEXT),
                        parameter("idea", "The idea in one sentence; needed for a new plan.", DeskTool.Kind.TEXT),
                        parameter("entry", "Price to buy at.", DeskTool.Kind.NUMBER),
                        parameter("stop", "Price at which the idea was wrong; below the entry.", DeskTool.Kind.NUMBER),
                        parameter("target", "Price at which the gain is taken; above the entry.", DeskTool.Kind.NUMBER),
                        parameter("currency", "Currency of these prices when it is not the one at home, e.g. EUR for a US share.", DeskTool.Kind.TEXT),
                        parameter("product", "WKN or ISIN of the warrant, knock-out or certificate to buy instead of the share.", DeskTool.Kind.TEXT),
                        parameter("max_loss", "The most this trade may lose at the stop, in euro; left out, the user's usual amount.", DeskTool.Kind.NUMBER),
                        parameter("quantity", "Pieces, only when the user names them.", DeskTool.Kind.NUMBER),
                        parameter("holding_days", "Trading days the idea may take from today.", DeskTool.Kind.NUMBER),
                        parameter("until", "Last day instead of holding_days. " + ToolArguments.DAY, DeskTool.Kind.TEXT),
                        parameter("wrong_if", "What would prove the idea wrong.", DeskTool.Kind.TEXT),
                        parameter("against", "Arguments against it, separated by semicolons.", DeskTool.Kind.TEXT),
                        parameter("exaggerated", "After bad news: why the price fell too far.", DeskTool.Kind.TEXT),
                        parameter("still_true", "After bad news: what still holds for the company.", DeskTool.Kind.TEXT),
                        parameter("source", "Headline or link behind the idea.", DeskTool.Kind.TEXT),
                        parameter("reason", "Why the plan changes, when something in it is replaced.", DeskTool.Kind.TEXT),
                        parameter("another", "true for a second plan on a security that has one running.", DeskTool.Kind.FLAG)),
                arguments -> DeskToolResult.text(write(ToolArguments.of(arguments)))));
    }

    private static DeskTool.Parameter parameter(String name, String description, DeskTool.Kind kind) {
        return new DeskTool.Parameter(name, description, kind, false);
    }

    // ── Reading ────────────────────────────────────────────────

    String list() {
        List<TradePlan> plans = desk.plans().plans();
        if (plans.isEmpty()) return "Es gibt noch keinen Handelsplan.";
        List<String> lines = new ArrayList<>();
        List<TradePlan> running = plans.stream().filter(PlanTools::running).toList();
        List<TradePlan> done = plans.stream().filter(plan -> !running(plan)).toList();
        lines.add(running.isEmpty() ? "Kein laufender Plan." : running.size() == 1 ? "Ein laufender Plan:" : running.size() + " laufende Pläne:");
        running.stream().limit(MOST).forEach(plan -> lines.add("- " + line(plan)));
        if (running.size() > MOST) lines.add("Dazu " + (running.size() - MOST) + " weitere.");
        if (!done.isEmpty()) {
            lines.add("Nicht mehr aktiv:");
            done.stream().limit(MOST / 3).forEach(plan -> lines.add("- " + line(plan)));
            if (done.size() > MOST / 3) lines.add("Dazu " + (done.size() - MOST / 3) + " ältere.");
        }
        return String.join("\n", lines);
    }

    private String line(TradePlan plan) {
        PlanVersion now = plan.current();
        List<String> parts = new ArrayList<>();
        parts.add(title(plan.underlyingInstrument()));
        if (!running(plan)) parts.add(now.state().label());
        parts.add("„" + shortened(now.thesis().event()) + "“");
        now.levels().ifPresent(levels -> parts.add(levels(levels)));
        String bought = bought(now);
        if (!bought.isEmpty()) parts.add(bought);
        if (now.thesis().deadline() != null && running(plan)) parts.add("bis " + day(now.thesis().deadline()));
        parts.add("Nummer " + number(plan));
        return String.join(" · ", parts);
    }

    String read(String words) {
        Found found = find(words);
        if (found.plan() == null) return found.problem();
        return text(found.plan(), found.further());
    }

    private String text(TradePlan plan, int further) {
        PlanVersion now = plan.current();
        Thesis thesis = now.thesis();
        List<String> lines = new ArrayList<>();
        lines.add(title(plan.underlyingInstrument()) + " · " + now.state().label() + " · Nummer " + number(plan)
                + (further == 0 ? "" : further == 1 ? " · es gibt noch einen Plan dazu" : " · es gibt noch " + further + " Pläne dazu"));
        lines.add("Idee: " + thesis.event() + (thesis.origin() == Thesis.Origin.MACHINE_SUGGESTED ? " (von einem Berater aufgeschrieben)" : ""));
        if (now.levels().isPresent()) levels(plan, now.levels().get(), lines);
        else lines.add("Einstieg, Stopp und Ziel sind noch offen.");
        product(now, lines);
        if (thesis.deadline() != null) {
            lines.add("Letzter Tag " + day(thesis.deadline()) + ", " + BriefingText.until(thesis.deadline(), today())
                    + (thesis.maxHoldingDays() > 0 ? "; höchstens " + thesis.maxHoldingDays() + " Handelstage" : ""));
        }
        said(lines, "Der Kurs ist zu weit gefallen, weil", thesis.overreaction());
        said(lines, "Weiterhin gilt", thesis.persistingAssumption());
        said(lines, "Falsch ist die Idee, wenn", thesis.invalidation());
        said(lines, "Dagegen spricht", String.join("; ", thesis.counterArguments()));
        said(lines, "Der Chart widerspricht", now.chartDeviation());
        said(lines, "Quelle", thesis.source());
        position(plan, lines);
        if (plan.versions().size() > 1) {
            lines.add("Verlauf: " + String.join("; ", plan.versions().stream().skip(Math.max(0, plan.versions().size() - 6))
                    .map(version -> BriefingText.shortDay(LocalDate.ofInstant(version.createdAt(), zone)) + " " + version.reason()).toList()));
        }
        return String.join("\n", lines);
    }

    private static void said(List<String> lines, String label, String text) {
        if (!text.isBlank()) lines.add(label + ": " + text);
    }

    /** The three prices, and where the price stands between them. */
    private void levels(TradePlan plan, PlanLevels levels, List<String> lines) {
        double entry = levels.entry().doubleValue();
        lines.add(levels(levels) + " (Stopp " + BriefingText.signed((levels.stop().doubleValue() / entry - 1) * 100) + ", Ziel "
                + BriefingText.signed((levels.target().doubleValue() / entry - 1) * 100) + ", Chance " + BriefingText.number(levels.chancePerRisk(), 1) + " zu Risiko 1)");
        if (!running(plan)) return;
        try {
            now(plan.underlyingInstrument(), levels.currency()).ifPresent(live -> {
                double price = live.value().doubleValue();
                String where = price <= levels.stop().doubleValue() ? beside(price, entry)
                        + (holdings(plan).filter(Holdings::confirmedFlat).isPresent() ? "; der Stopp gilt erst nach dem Kauf" : ", am Stopp oder darunter")
                        : price >= levels.target().doubleValue() ? "am Ziel oder darüber"
                        : beside(price, entry) + ", " + BriefingText.percent((1 - levels.stop().doubleValue() / price) * 100) + " über dem Stopp, "
                        + BriefingText.percent((levels.target().doubleValue() / price - 1) * 100) + " bis zum Ziel";
                lines.add("Kurs jetzt " + BriefingText.price(live.value(), live.currency()) + " (" + live.listing().venue() + "): " + where);
            });
        } catch (RuntimeException unavailable) {
            lines.add("Kein laufender Kurs: " + NamedSecurities.reason(unavailable));
        }
    }

    private static String beside(double price, double entry) {
        double percent = (price / entry - 1) * 100;
        return Math.abs(percent) < 0.05 ? "am Einstieg" : BriefingText.percent(Math.abs(percent)) + (percent > 0 ? " über" : " unter") + " dem Einstieg";
    }

    private Optional<LivePrices.Live> now(InstrumentRef reference, String currency) {
        return instrument(reference).flatMap(share -> prices.listing(share, currency)).flatMap(prices::price);
    }

    private void product(PlanVersion now, List<String> lines) {
        String bought = bought(now);
        String most = now.levels().map(PlanLevels::maxLoss).map(loss -> "höchster Verlust am Stopp " + money(loss)).orElse("");
        if (!bought.isEmpty() || !most.isEmpty()) lines.add("Kauf: " + String.join(", ", List.of(bought.isEmpty() ? "Stückzahl offen" : bought, most).stream().filter(part -> !part.isEmpty()).toList()));
        now.product().flatMap(this::instrument).flatMap(products).ifPresent(situation -> {
            String price = situation.price().map(value -> ", jetzt " + BriefingText.price(value, situation.currency())).orElse("");
            lines.add(ProductText.describe(situation.link()) + price);
            String sentence = ProductText.sentence(situation);
            if (!sentence.isEmpty()) lines.add(sentence);
        });
    }

    /** "40 Stück Demo Call 60 (WKN DEMO12)"; empty while neither pieces nor a product are known. */
    private static String bought(PlanVersion now) {
        String what = now.product().map(PlanTools::title).orElse("");
        return (now.levels().flatMap(PlanLevels::pieces).map(PlanTools::pieces).orElse("") + " " + what).strip();
    }

    /** What the depot has of what this plan buys; empty while no depot is known. */
    private Optional<Holdings> holdings(TradePlan plan) {
        AccountState account = desk.data().account();
        return account == null || account.account() == null ? Optional.empty()
                : Optional.of(desk.costs().holdings(account, plan.current().product().orElse(plan.underlyingInstrument()).instrumentId()));
    }

    /** What the user holds of it, as far as the depot is known. */
    private void position(TradePlan plan, List<String> lines) {
        Holdings holdings = holdings(plan).orElse(null);
        if (holdings == null) return;
        if (holdings.confirmedFlat()) lines.add("Im Depot: noch nichts davon.");
        else if (holdings.total() != null && holdings.total().signum() > 0) {
            lines.add("Im Depot: " + pieces(holdings.total())
                    + holdings.free().filter(free -> free.compareTo(holdings.total()) < 0).map(free -> ", davon frei " + BriefingText.number(free, 2)).orElse("")
                    + (holdings.status() == Holdings.Status.STALE ? " (letzter bekannter Stand)" : ""));
        }
        desk.monitor().position(plan.id()).ifPresent(status -> {
            status.unrealised().ifPresent(open -> lines.add("Ergebnis bei Verkauf jetzt: " + (open.signum() > 0 ? "+" : "") + money(open)));
            status.remainderBreakEven().flatMap(even -> even.price()).ifPresent(price -> lines.add("Der Rest deckt die Kosten ab " + BriefingText.price(price, "EUR")));
            for (ExitSignal signal : status.signals()) lines.add("Verkaufssignal: " + String.join(" ", signal.explanation()));
        });
    }

    // ── Which plan is meant ────────────────────────────────────

    /**
     * @param further how many more plans there are on the same security
     * @param problem why there is none; empty when there is one
     */
    private record Found(TradePlan plan, int further, String problem) {
    }

    private Found find(String words) {
        List<TradePlan> plans = desk.plans().plans();
        if (plans.isEmpty()) return new Found(null, 0, "Es gibt noch keinen Handelsplan.");
        String asked = words.strip().toLowerCase(Locale.ROOT).replaceFirst("^(nummer|plan)[ -]+", "");
        if (asked.isEmpty()) return new Found(null, 0, "Welcher Plan? " + known(plans));
        Optional<TradePlan> numbered = asked.length() < 6 ? Optional.empty() : plans.stream().filter(plan -> bare(plan).startsWith(asked)).findFirst();
        if (numbered.isPresent()) return new Found(numbered.get(), 0, "");
        List<TradePlan> named = plans.stream().filter(plan -> references(plan).anyMatch(reference -> called(reference, asked))).toList();
        if (named.isEmpty()) {
            NamedSecurities.Found security = securities.find(words);
            if (security.known()) named = on(InstrumentRef.of(security.instrument()));
        }
        if (named.isEmpty()) return new Found(null, 0, "Zu „" + words.strip() + "“ gibt es keinen Plan. " + known(plans));
        return new Found(named.stream().filter(PlanTools::running).findFirst().orElse(named.get(0)), named.size() - 1, "");
    }

    /** Plans on a security or with it as the product to buy. */
    private List<TradePlan> on(InstrumentRef security) {
        return desk.plans().plans().stream().filter(plan -> references(plan).anyMatch(security::sameInstrument)).toList();
    }

    private static Stream<InstrumentRef> references(TradePlan plan) {
        return Stream.concat(Stream.of(plan.underlyingInstrument()), plan.current().product().stream());
    }

    private static boolean called(InstrumentRef reference, String asked) {
        return asked.equalsIgnoreCase(reference.wkn()) || asked.equalsIgnoreCase(reference.isin()) || asked.equalsIgnoreCase(reference.instrumentId())
                || asked.length() > 2 && reference.name().toLowerCase(Locale.ROOT).contains(asked);
    }

    private static String known(List<TradePlan> plans) {
        return "Pläne gibt es zu: " + String.join(", ", plans.stream().map(plan -> plan.underlyingInstrument().label()).distinct().limit(10).toList()) + ".";
    }

    private static String bare(TradePlan plan) {
        return plan.id().value().replaceFirst("^plan-", "").toLowerCase(Locale.ROOT);
    }

    private static String number(TradePlan plan) {
        String bare = bare(plan);
        return bare.substring(0, Math.min(8, bare.length()));
    }

    /** Whether the user still follows it; one whose last day has passed can be prolonged. */
    private static boolean running(TradePlan plan) {
        return plan.current().state() == ThesisState.ACTIVE || plan.current().state() == ThesisState.EXPIRED;
    }

    // ── Writing ────────────────────────────────────────────────

    String write(ToolArguments given) {
        if (given.has("plan")) {
            Found found = find(given.text("plan"));
            if (found.plan() == null) return found.problem();
            if (!running(found.plan())) return "Dieser Plan ist " + found.plan().current().state().label() + ". Schreib einen neuen, der alte bleibt, wie er war.";
            return change(found.plan(), given);
        }
        if (!given.has("security")) throw new IllegalArgumentException("Nenn mit security die Aktie für einen neuen Plan, oder mit plan den, der sich ändert.");
        NamedSecurities.Found found = securities.find(given.text("security"));
        if (!found.known()) return found.problem();
        Instrument share = found.instrument();
        ProductLink link = links.get().await(share, PATIENCE);
        // Whoever names the warrant plans on what moves it.
        Instrument product = link.product() ? share : null;
        if (product != null) {
            if (!link.known()) return "Was hinter " + securities.title(product) + " steht, ist noch nicht bekannt. Nenn die Aktie als security und den Schein als product.";
            share = link.subject();
        }
        Optional<TradePlan> running = on(InstrumentRef.of(share)).stream().filter(PlanTools::running).findFirst();
        if (running.isPresent() && !given.flag("another")) {
            return "Dazu läuft schon ein Plan: " + line(running.get()) + ". Ändere ihn mit plan=" + number(running.get()) + ", oder setz another=true für einen zweiten.";
        }
        if (!given.has("idea")) throw new IllegalArgumentException("Schreib mit idea in einem Satz, worum es geht.");
        Draft draft = draft(share, null, product, given);
        TradePlan plan = desk.plans().open(InstrumentRef.of(share), draft.thesis(), TradePlan.OpenedFrom.OTHER);
        if (draft.levels() != null || draft.product() != null) plan = desk.plans().revise(plan.id(), draft.change(null), told(plan.current(), draft));
        return answer("Plan angelegt.", plan, draft);
    }

    private String change(TradePlan plan, ToolArguments given) {
        PlanVersion before = plan.current();
        Instrument share = instrument(plan.underlyingInstrument()).orElseThrow(() -> new IllegalStateException(plan.underlyingInstrument().label() + " ist gerade nicht zu finden."));
        Draft draft = draft(share, before, null, given);
        List<String> replaced = replaced(before, draft);
        if (!draft.changes(before)) return "Nichts geändert, das steht schon so im Plan.\n" + text(plan, 0);
        String reason = given.text("reason");
        if (reason.isEmpty() && !replaced.isEmpty()) {
            throw new IllegalArgumentException("Im Plan steht schon etwas anderes: " + String.join(", ", replaced) + ". Nenn mit reason, warum es sich ändert.");
        }
        if (reason.isEmpty()) reason = told(before, draft);
        return answer("Plan geändert.", desk.plans().revise(plan.id(), draft.change(before), reason), draft);
    }

    /** What changes, for the plan's own history. */
    private static String told(PlanVersion before, Draft draft) {
        List<String> told = new ArrayList<>();
        if (draft.takes(before)) told.add("Papier gewählt: " + title(InstrumentRef.of(draft.product().instrument())));
        PlanLevels was = before.levels().orElse(null), is = draft.levels();
        if (is != null && (was == null || !was.currency().equals(is.currency()))) {
            told.add("Kurse festgelegt: " + levels(is));
        } else if (is != null) {
            moved(told, "Einstieg", was.entry(), is.entry(), is.currency());
            moved(told, "Stopp", was.stop(), is.stop(), is.currency());
            moved(told, "Ziel", was.target(), is.target(), is.currency());
            if (is.maxLoss() != null && (was.maxLoss() == null || !is.maxLoss().sameValue(was.maxLoss()))) told.add("Höchster Verlust " + money(is.maxLoss()));
            if (told.isEmpty() && is.quantity() != null && (was.quantity() == null || is.quantity().compareTo(was.quantity()) != 0)) told.add(pieces(is.quantity()));
        }
        Thesis then = before.thesis(), now = draft.thesis();
        List<String> added = new ArrayList<>();
        added(added, "was die Idee widerlegt", then.invalidation(), now.invalidation());
        added(added, "Gegenargumente", String.join(";", then.counterArguments()), String.join(";", now.counterArguments()));
        added(added, "warum der Kurs zu weit gefallen ist", then.overreaction(), now.overreaction());
        added(added, "was weiterhin gilt", then.persistingAssumption(), now.persistingAssumption());
        added(added, "Quelle", then.source(), now.source());
        if (!added.isEmpty()) told.add("Ergänzt: " + String.join(", ", added));
        return told.isEmpty() ? "Ergänzt" : String.join(". ", told);
    }

    private static void moved(List<String> told, String what, BigDecimal was, BigDecimal is, String currency) {
        String unit = LivePrices.unit(currency);
        if (was.compareTo(is) != 0) told.add(what + " von " + BriefingText.price(was, unit) + " auf " + BriefingText.price(is, unit));
    }

    private static void added(List<String> added, String what, String was, String is) {
        if (was.isBlank() && !is.isBlank()) added.add(what);
    }

    private String answer(String done, TradePlan plan, Draft draft) {
        return (done + " " + String.join(" ", draft.notes())).strip() + "\n" + text(plan, 0);
    }

    /**
     * A plan as it will stand.
     *
     * @param levels  null while they are open
     * @param product a product chosen with this change; null when that stays as it is
     * @param notes   what the user should hear about it
     */
    private record Draft(Thesis thesis, PlanLevels levels, ProductLink product, List<String> notes) {
        /** @param before null for a new plan, whose thesis is written already */
        PlanChange change(PlanVersion before) {
            return new PlanChange(before == null || thesis.equals(before.thesis()) ? null : thesis, null, null,
                    product == null ? null : InstrumentRef.of(product.instrument()), product == null ? null : product.terms().orElse(null),
                    null, null, null, null, levels);
        }

        boolean changes(PlanVersion before) {
            return !thesis.equals(before.thesis()) || !Optional.ofNullable(levels).equals(before.levels()) || takes(before);
        }

        /** Whether a product is chosen that the plan did not have. */
        boolean takes(PlanVersion before) {
            return product != null && !before.product().map(InstrumentRef.of(product.instrument())::sameInstrument).orElse(false);
        }
    }

    /** What the user had written and what now reads differently; the prices speak for themselves. */
    private static List<String> replaced(PlanVersion before, Draft draft) {
        Thesis was = before.thesis(), is = draft.thesis();
        List<String> replaced = new ArrayList<>();
        other(replaced, "die Idee", was.event(), is.event());
        other(replaced, "was sie widerlegt", was.invalidation(), is.invalidation());
        other(replaced, "die Gegenargumente", String.join(";", was.counterArguments()), String.join(";", is.counterArguments()));
        other(replaced, "warum der Kurs zu weit gefallen ist", was.overreaction(), is.overreaction());
        other(replaced, "was weiterhin gilt", was.persistingAssumption(), is.persistingAssumption());
        if (was.deadline() != null && !was.deadline().equals(is.deadline())) replaced.add("der letzte Tag " + BriefingText.shortDay(was.deadline()));
        if (draft.product() != null) {
            before.product().filter(product -> !product.sameInstrument(InstrumentRef.of(draft.product().instrument()))).ifPresent(product -> replaced.add("das Papier " + product.label()));
        }
        return replaced;
    }

    private static void other(List<String> replaced, String what, String was, String is) {
        if (!was.isBlank() && !was.equals(is)) replaced.add(what);
    }

    /** @param before null for a new plan */
    private Draft draft(Instrument share, PlanVersion before, Instrument named, ToolArguments given) {
        List<String> notes = new ArrayList<>();
        Instrument wanted = named;
        if (given.has("product")) {
            NamedSecurities.Found found = securities.find(given.text("product"));
            if (!found.known()) throw new IllegalArgumentException("Das Papier: " + found.problem());
            wanted = found.instrument();
        }
        ProductLink product = wanted == null ? null : product(share, wanted, notes);
        LocalDate until = until(share, before, given);
        PlanLevels levels = levels(share, before, given);
        if (levels != null && given.has("quantity")) sized(share, levels, before, product, until, notes);
        else if (levels != null && counts(before, levels, product, given)) levels = sized(share, levels.withQuantity(null), before, product, until, notes);
        if (levels != null && before != null && before.levels().isPresent() && before.levels().get().currency().equals(levels.currency())
                && levels.stop().compareTo(before.levels().get().stop()) < 0) {
            notes.add("Der Stopp liegt damit tiefer als vorher, je Stück kann mehr verloren gehen.");
        }
        return new Draft(thesis(share, before, levels, until, given), levels, product, notes);
    }

    /** Whether the number of pieces has to be worked out again. */
    private static boolean counts(PlanVersion before, PlanLevels levels, ProductLink product, ToolArguments given) {
        return before == null || product != null || levels.quantity() == null || given.has("max_loss")
                || before.levels().map(was -> !was.equals(levels)).orElse(true);
    }

    private ProductLink product(Instrument share, Instrument wanted, List<String> notes) {
        ProductLink link = links.get().await(wanted, PATIENCE);
        if (!link.product()) throw new IllegalArgumentException(securities.title(wanted) + " ist kein Schein und kein Zertifikat.");
        if (link.known() && !InstrumentRef.of(link.subject()).sameInstrument(InstrumentRef.of(share))) {
            throw new IllegalArgumentException(securities.title(wanted) + " bezieht sich auf " + link.subject().name() + ", nicht auf " + share.name() + ".");
        }
        if (!link.known()) notes.add("Worauf sich " + securities.title(wanted) + " bezieht, ist noch nicht bekannt; prüft das zusammen.");
        return link;
    }

    /** The prices as given, the rest as it was; null while there are none. */
    private PlanLevels levels(Instrument share, PlanVersion before, ToolArguments given) {
        PlanLevels was = before == null ? null : before.levels().orElse(null);
        BigDecimal entry = given.number("entry").orElse(was == null ? null : was.entry());
        BigDecimal stop = given.number("stop").orElse(was == null ? null : was.stop());
        BigDecimal target = given.number("target").orElse(was == null ? null : was.target());
        if (entry == null && stop == null && target == null) {
            if (given.has("quantity") || given.has("max_loss")) throw new IllegalArgumentException("Dazu gehören auch entry, stop und target.");
            return null;
        }
        List<String> open = new ArrayList<>();
        if (entry == null) open.add("entry");
        if (stop == null) open.add("stop");
        if (target == null) open.add("target");
        if (!open.isEmpty()) throw new IllegalArgumentException("Die drei Kurse gehören zusammen, es fehlt noch " + String.join(" und ", open) + ".");
        String asked = given.text("currency").toUpperCase(Locale.ROOT);
        String currency = !asked.isEmpty() ? asked : was == null ? "" : was.currency();
        Optional<Listing> venue = Optional.empty();
        try {
            venue = prices.listing(share, currency);
        } catch (RuntimeException unavailable) {
            // Without a connection the prices still stand.
        }
        Money loss = given.number("max_loss").map(amount -> new Money(amount, TraderProfile.CURRENCY))
                .orElseGet(() -> was == null || was.maxLoss() == null ? profile.get().lossPerTrade() : was.maxLoss());
        return new PlanLevels(entry, stop, target, currency.isEmpty() ? venue.map(Listing::currency).orElse(share.currency()) : currency,
                venue.map(listing -> listing.id().value()).orElse(""), loss, given.number("quantity").orElse(was == null ? null : was.quantity()));
    }

    /**
     * The levels with the number of pieces they allow, and in the notes what these cost. Pieces the user named stay as
     * they are; without them the number stays open when it cannot be told, and the notes say why.
     */
    private PlanLevels sized(Instrument share, PlanLevels levels, PlanVersion before, ProductLink chosen, LocalDate until, List<String> notes) {
        Instrument product = chosen != null ? chosen.instrument() : before == null ? null : before.product().flatMap(this::instrument).orElse(null);
        PlanSizing sizing = new PlanSizing(desk.costs(), rates.get(), clock);
        try {
            if (product == null && share.isIndex()) throw new IllegalStateException("Einen Index kann man nicht direkt kaufen, dafür braucht der Plan einen Schein.");
            PlanSize size = product == null ? sizing.share(levels, prices.listing(share, levels.currency()).orElse(null), profile.get())
                    : sizing.product(levels, products.apply(product).orElseThrow(() -> new IllegalStateException("Das Papier lässt sich gerade nicht berechnen.")),
                    prices.listing(product, "").orElse(null), until, profile.get());
            notes.add(size(size, levels));
            return levels.withQuantity(size.none() ? null : size.quantity());
        } catch (RuntimeException unknown) {
            notes.add((levels.pieces().isPresent() ? "Was das kostet, lässt sich gerade nicht sagen: " : "Die Stückzahl fehlt noch: ") + NamedSecurities.reason(unknown));
            return levels;
        }
    }

    private static String size(PlanSize size, PlanLevels levels) {
        String each = BriefingText.price(size.price(), size.currency());
        if (size.none()) {
            return "Bei " + each + " je Stück passt nicht einmal ein Stück in den Rahmen von " + money(levels.maxLoss()) + " Verlust.";
        }
        boolean over = levels.maxLoss() != null && size.loss().compareTo(levels.maxLoss()) > 0;
        return pieces(size.quantity()) + " zu etwa " + each + " kosten " + money(size.stake()) + ". Am Stopp gehen etwa " + money(size.loss())
                + " verloren" + (over ? ", mehr als die " + money(levels.maxLoss()) + ", die dieser Handel kosten darf" : "") + ". Am Ziel "
                + (size.gain().signum() >= 0 ? "kommen etwa " + money(size.gain()) + " dazu" : "fehlen trotzdem etwa " + money(size.gain().negate()))
                + ", Gebühren " + (size.feesAssumed() ? "angenommen" : "eingerechnet") + "."
                + (size.limit() == PositionSize.Limit.STAKE ? " Mehr lässt der höchste Einsatz je Handel nicht zu." : "");
    }

    private LocalDate until(Instrument share, PlanVersion before, ToolArguments given) {
        Optional<LocalDate> named = given.dayFrom("until", today(), today());
        if (named.isPresent()) {
            if (!named.get().isAfter(today())) throw new IllegalArgumentException("Der letzte Tag muss in der Zukunft liegen.");
            return named.get();
        }
        if (given.has("holding_days")) return MarketDays.plus(market(share), today(), given.whole("holding_days", 1, LONGEST_HOLDING));
        if (before != null && before.thesis().deadline() != null) return before.thesis().deadline();
        return MarketDays.plus(market(share), today(), profile.get().horizon().tradingDays());
    }

    private Thesis thesis(Instrument share, PlanVersion before, PlanLevels levels, LocalDate until, ToolArguments given) {
        Thesis was = before != null ? before.thesis() : new Thesis("", null, clock.instant(), "", "", "", "", List.of(), Direction.LONG, null, null, null, "", 0,
                Thesis.Origin.MACHINE_SUGGESTED);
        String idea = or(given, "idea", was.event());
        String wrong = or(given, "wrong_if", was.invalidation());
        String exaggerated = or(given, "exaggerated", was.overreaction());
        String holds = or(given, "still_true", was.persistingAssumption());
        List<String> against = !given.has("against") ? was.counterArguments()
                : Arrays.stream(given.text("against").split("[;\\n]")).map(String::strip).filter(one -> !one.isEmpty()).toList();
        boolean same = idea.equals(was.event()) && wrong.equals(was.invalidation()) && exaggerated.equals(was.overreaction()) && holds.equals(was.persistingAssumption())
                && against.equals(was.counterArguments());
        return new Thesis(idea, was.publishedAt(), was.noticedAt(), or(given, "source", was.source()), exaggerated, holds, wrong, against, was.direction(),
                levels == null ? was.expectedMovePercent() : move(levels), levels == null ? was.targetPrice() : levels.target(), until, was.marketRegime(),
                until.equals(was.deadline()) ? was.maxHoldingDays() : MarketDays.between(market(share), today(), until),
                // Whoever words the idea is its author; a moved stop changes no author.
                same ? was.origin() : Thesis.Origin.MACHINE_SUGGESTED);
    }

    private static String or(ToolArguments given, String name, String was) {
        return given.has(name) ? given.text(name) : was;
    }

    private static BigDecimal move(PlanLevels levels) {
        return levels.target().divide(levels.entry(), 6, RoundingMode.HALF_UP).subtract(BigDecimal.ONE).movePointRight(2).setScale(1, RoundingMode.HALF_UP);
    }

    // ── Words ──────────────────────────────────────────────────

    private Optional<Instrument> instrument(InstrumentRef reference) {
        NamedSecurities.Found found = securities.find(reference.key());
        return found.known() ? Optional.of(found.instrument()) : desk.data().instrument(reference);
    }

    private static String market(Instrument share) {
        return share.isin().startsWith("US") ? "us" : "de";
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(zone));
    }

    private String day(LocalDate day) {
        return BriefingText.day(day, today());
    }

    private static String title(InstrumentRef reference) {
        return reference.label() + (reference.wkn().isEmpty() || reference.name().isEmpty() ? "" : " (WKN " + reference.wkn() + ")");
    }

    private static String levels(PlanLevels levels) {
        String currency = LivePrices.unit(levels.currency());
        return "Einstieg " + BriefingText.price(levels.entry(), currency) + ", Stopp " + BriefingText.price(levels.stop(), currency) + ", Ziel "
                + BriefingText.price(levels.target(), currency);
    }

    private static String money(Money amount) {
        return BriefingText.price(amount.amount(), amount.currency());
    }

    private static String pieces(BigDecimal count) {
        return BriefingText.number(count, 2) + " Stück";
    }

    private static String shortened(String text) {
        return text.length() <= 90 ? text : text.substring(0, 89).strip() + "…";
    }
}
