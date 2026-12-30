package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.impact.CaseImpact.CompanyStep;
import com.aresstack.aitrader.application.impact.CaseImpact.CountryStep;
import com.aresstack.aitrader.application.impact.CaseImpact.IndustryStep;
import com.aresstack.aitrader.application.impact.CaseImpact.Reason;
import com.aresstack.aitrader.application.impact.ImpactRules.CountryRule;
import com.aresstack.aitrader.application.impact.ImpactRules.Exposure;
import com.aresstack.aitrader.application.impact.ImpactRules.Rule;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.CaseReport;
import com.aresstack.aitrader.domain.world.Certainty;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Follows an event to the countries, industries and companies it reaches, and from a company back to the events that
 * reach it. It only joins what is written down: the event's reports, the rule table and documented shares of sales.
 */
public final class ImpactChain {
    /** From this share on a country is an essential part of a company's business. */
    private static final double ESSENTIAL_PERCENT = 10;
    private static final double SMALLEST_PERCENT = 5;
    private static final int NAMED_COUNTRIES = 6;
    private static final int REMEMBERED_HEADLINES = 20_000;

    /** An event seen from one company. */
    public record CompanyCase(WorldCase worldCase, CaseDirection assumed, boolean reported, CompanyStep step) {
    }

    private final ImpactRules rules;
    private final Companies companies;
    private final WorldCountries countries;
    private final Function<String, List<Exposure>> ownLinks;
    private final Map<String, Set<String>> namedBefore = new ConcurrentHashMap<>();

    /**
     * @param ownLinks shares of sales the user recorded or the annual reports gave, by ISIN; they are used besides the
     *                 documented ones of the table
     */
    public ImpactChain(ImpactRules rules, Companies companies, WorldCountries countries, Function<String, List<Exposure>> ownLinks) {
        this.rules = rules;
        this.companies = companies;
        this.countries = countries;
        this.ownLinks = ownLinks;
    }

    public Companies companies() {
        return companies;
    }

    public WorldCountries countries() {
        return countries;
    }

    /** The direction a chain is told for when nobody assumes another one: the reported one, else the event's first. */
    public static CaseDirection expected(WorldCase worldCase) {
        return worldCase.direction() == CaseDirection.OPEN ? CaseDirection.TOWARDS : worldCase.direction();
    }

    /**
     * @param assumed the direction to assume; null for the one the reports point to
     * @param own     the shares the user holds or watches
     */
    public CaseImpact of(WorldCase worldCase, CaseDirection assumed, Collection<Company> own) {
        CaseDirection direction = assumed == null || assumed == CaseDirection.OPEN ? expected(worldCase) : assumed;
        List<Rule> valid = valid(worldCase);
        Map<String, Integer> named = named(worldCase);
        Map<String, Company> all = new LinkedHashMap<>();
        Set<String> owned = new LinkedHashSet<>();
        for (Company company : own) {
            all.put(company.isin(), company);
            owned.add(company.isin());
        }
        for (Company company : companies.all()) all.putIfAbsent(company.isin(), company);

        Map<Rule, List<Company>> reached = new LinkedHashMap<>();
        List<CompanyStep> steps = new ArrayList<>();
        for (Company company : all.values()) {
            step(worldCase, direction, company, owned.contains(company.isin()), named.getOrDefault(company.isin(), 0), valid, reached)
                    .ifPresent(steps::add);
        }
        steps.sort(Comparator.comparing((CompanyStep step) -> !step.own()).thenComparing(CompanyStep::certainty)
                .thenComparing(step -> step.effect() == Effect.OPEN)
                .thenComparing(Comparator.comparingInt(CompanyStep::named).reversed())
                .thenComparingInt(step -> step.company().size())
                .thenComparing(step -> !step.company().american())
                .thenComparing(step -> step.company().name()));
        return new CaseImpact(worldCase, direction, direction == worldCase.direction(), countrySteps(worldCase, direction),
                industrySteps(worldCase, direction, valid, reached), List.copyOf(steps));
    }

    /**
     * How an event reaches the given companies only, in their order; those it does not reach are left out.
     *
     * @param assumed the direction to assume; null for the one the reports point to
     */
    public List<CompanyStep> reach(WorldCase worldCase, CaseDirection assumed, Collection<Company> some) {
        CaseDirection direction = assumed == null || assumed == CaseDirection.OPEN ? expected(worldCase) : assumed;
        List<Rule> valid = valid(worldCase);
        Map<String, Integer> named = named(worldCase);
        List<CompanyStep> steps = new ArrayList<>();
        for (Company company : some) {
            step(worldCase, direction, company, true, named.getOrDefault(company.isin(), 0), valid, null).ifPresent(steps::add);
        }
        return steps;
    }

    /** The events that reach a company, the surest first, in the order of the given events otherwise. */
    public List<CompanyCase> cases(Company company, Collection<WorldCase> cases) {
        List<CompanyCase> found = new ArrayList<>();
        for (WorldCase worldCase : cases) {
            CaseDirection direction = expected(worldCase);
            for (CompanyStep step : reach(worldCase, direction, List.of(company))) {
                found.add(new CompanyCase(worldCase, direction, direction == worldCase.direction(), step));
            }
        }
        found.sort(Comparator.comparing(entry -> entry.step().certainty()));
        return found;
    }

    /** The countries a company sells much to or buys much from, the largest share first. */
    public List<Exposure> exposures(String isin) {
        Map<String, Exposure> byCountry = new LinkedHashMap<>();
        for (Exposure exposure : ownLinks.apply(isin)) byCountry.put(exposure.supply() + exposure.country(), exposure);
        // A figure read from a published report beats an entry without one.
        for (Exposure exposure : rules.exposures(isin)) {
            byCountry.merge(exposure.supply() + exposure.country(), exposure, (mine, table) -> mine.percent() == null ? table : mine);
        }
        List<Exposure> all = new ArrayList<>(byCountry.values());
        all.sort(Comparator.comparingDouble((Exposure exposure) -> exposure.percent() == null ? 0 : exposure.percent()).reversed());
        return all;
    }

    /** "42 % des Umsatzes entstehen in China (Geschäftsjahr bis September 2026)." */
    public String describe(Exposure exposure) {
        String where = countries.inside(exposure.country());
        String when = exposure.period().isEmpty() ? "" : " (" + exposure.period() + ")";
        if (exposure.percent() == null) return "Die Firma " + (exposure.supply() ? "kauft" : "verkauft") + " auch " + where + when + ".";
        String share = percent(exposure.percent());
        if (exposure.supply()) return share + " des Einkaufs kommen aus " + countries.dative(exposure.country()) + when + ".";
        return exposure.what().equals(Exposure.SALES) ? share + " des Umsatzes entstehen " + where + when + "."
                : share + " der " + exposure.what() + " werden " + where + " verkauft" + when + ".";
    }

    static String percent(double value) {
        return new BigDecimal(value).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',') + " %";
    }

    private List<Rule> valid(WorldCase worldCase) {
        Set<String> about = worldCase.countries();
        return rules.rules(worldCase.rules()).stream()
                .filter(rule -> rule.reach().onlyWhen().isEmpty() || rule.reach().onlyWhen().stream().anyMatch(about::contains)).toList();
    }

    private Map<String, Integer> named(WorldCase worldCase) {
        if (namedBefore.size() > REMEMBERED_HEADLINES) namedBefore.clear();
        Map<String, Integer> counts = new HashMap<>();
        for (CaseReport report : worldCase.reports()) {
            for (String isin : namedBefore.computeIfAbsent(report.headline(), companies::named)) counts.merge(isin, 1, Integer::sum);
        }
        return counts;
    }

    private Optional<CompanyStep> step(WorldCase worldCase, CaseDirection direction, Company company, boolean own, int named,
                                       List<Rule> valid, Map<Rule, List<Company>> reached) {
        List<Reason> reasons = new ArrayList<>();
        Certainty certainty = named > 0 ? Certainty.PROVEN : Certainty.GUESS;
        boolean special = valid.stream().anyMatch(rule -> !rule.everyIndustry() && meant(rule, company)
                && reaches(rule, worldCase, company, named));
        for (Rule rule : valid) {
            if (!meant(rule, company) || !reaches(rule, worldCase, company, named)) continue;
            // What is written for its own industry says more than what holds for everybody named.
            if (rule.everyIndustry() && rule.reach().kind() == Reach.Kind.NAMED && special) continue;
            if (reached != null) reached.computeIfAbsent(rule, key -> new ArrayList<>()).add(company);
            boolean whole = rule.everyIndustry() || rule.target().equals(company.isin()) || rule.target().equals(company.main());
            Certainty link = whole ? rule.certainty().and(Certainty.LIKELY) : Certainty.GUESS;
            String text = rule.reason(direction);
            List<Source> sources = new ArrayList<>(rule.sources());
            if (rule.reach().kind() == Reach.Kind.SALES || rule.reach().kind() == Reach.Kind.SUPPLY) {
                Exposure exposure = link(worldCase, company, rule.reach().kind() == Reach.Kind.SUPPLY).orElseThrow();
                text = describe(exposure) + " " + text;
                if (exposure.source() != null) sources.add(0, exposure.source());
                link = exposure.percent() != null && exposure.percent() >= ESSENTIAL_PERCENT ? Certainty.PROVEN : Certainty.LIKELY;
            }
            certainty = certainty.or(link);
            reasons.add(new Reason(text, whole ? "" : companies.industries().label(rule.target()), rule.effect(direction), link, sources));
        }
        if (named > 0) {
            String text = named == 1 ? "Eine Meldung zu diesem Vorgang nennt die Firma."
                    : named + " Meldungen zu diesem Vorgang nennen die Firma.";
            reasons.add(new Reason(text, "", Effect.OPEN, Certainty.PROVEN, List.of()));
        }
        if (reasons.isEmpty()) return Optional.empty();
        reasons.sort(Comparator.comparing((Reason reason) -> reason.effect() == Effect.OPEN).thenComparing(Reason::certainty));
        return Optional.of(new CompanyStep(company, own, together(reasons), certainty, List.copyOf(reasons), named));
    }

    private static boolean meant(Rule rule, Company company) {
        return rule.everyIndustry() || rule.target().equals(company.isin()) || company.industries().contains(rule.target());
    }

    private boolean reaches(Rule rule, WorldCase worldCase, Company company, int named) {
        return switch (rule.reach().kind()) {
            case ALL -> true;
            case HOME -> home(worldCase.actors(), company);
            case ABROAD -> !home(worldCase.actors(), company) && !company.home().isEmpty();
            case PARTNER -> !worldCase.partner().isEmpty() && home(List.of(worldCase.partner()), company);
            case SALES -> link(worldCase, company, false).isPresent();
            case SUPPLY -> link(worldCase, company, true).isPresent();
            case NAMED -> named > 0;
            case FROM -> rule.reach().from(company.home());
        };
    }

    private static boolean home(Collection<String> codes, Company company) {
        return codes.contains(company.home())
                || codes.contains(HeadlinePlaces.EURO_AREA) && HeadlinePlaces.euroMembers().contains(company.home());
    }

    /** The company's largest known share of sales or supplies in the countries the event is about, its own left out. */
    private Optional<Exposure> link(WorldCase worldCase, Company company, boolean supply) {
        Set<String> places = HeadlinePlaces.spread(worldCase.partner().isEmpty() ? worldCase.actors() : List.of(worldCase.partner()));
        return exposures(company.isin()).stream().filter(exposure -> exposure.supply() == supply)
                .filter(exposure -> places.contains(exposure.country()) && !exposure.country().equals(company.home()))
                .filter(exposure -> exposure.percent() == null || exposure.percent() >= SMALLEST_PERCENT).findFirst();
    }

    /** What several reasons say together: the clearly stronger side wins, otherwise it is mixed. */
    private static Effect together(List<Reason> reasons) {
        int helps = 0;
        int hurts = 0;
        boolean mixed = false;
        for (Reason reason : reasons) {
            int weight = 3 - reason.certainty().ordinal();
            if (reason.effect() == Effect.HELPS) helps += weight;
            else if (reason.effect() == Effect.HURTS) hurts += weight;
            else if (reason.effect() == Effect.MIXED) mixed = true;
        }
        if (helps == 0 && hurts == 0) return mixed ? Effect.MIXED : Effect.OPEN;
        if (helps >= 2 * hurts) return Effect.HELPS;
        if (hurts >= 2 * helps) return Effect.HURTS;
        return Effect.MIXED;
    }

    private List<IndustryStep> industrySteps(WorldCase worldCase, CaseDirection direction, List<Rule> valid, Map<Rule, List<Company>> reached) {
        List<IndustryStep> steps = new ArrayList<>();
        for (Rule rule : valid) {
            List<Company> group = new ArrayList<>(reached.getOrDefault(rule, List.of()));
            Optional<Industry> industry = companies.industries().find(rule.target());
            // A rule for one company is told with that company; a group without a listed company helps nobody.
            if (industry.isEmpty() && !rule.everyIndustry() || group.isEmpty()) continue;
            group.sort(Comparator.comparing((Company company) -> !company.main().equals(rule.target()))
                    .thenComparingInt(Company::size).thenComparing(company -> !company.american()).thenComparing(Company::name));
            Reason reason = new Reason(rule.reason(direction), "", rule.effect(direction), rule.certainty(), rule.sources());
            steps.add(new IndustryStep(industry.orElse(null), industry.map(Industry::label).orElse("Firmen"), scope(rule, worldCase),
                    rule.effect(direction), rule.certainty(), List.of(reason), List.copyOf(group)));
        }
        steps.sort(Comparator.comparing(IndustryStep::certainty).thenComparing(step -> step.effect() == Effect.MIXED));
        return List.copyOf(steps);
    }

    private String scope(Rule rule, WorldCase worldCase) {
        List<String> actors = worldCase.actors();
        return switch (rule.reach().kind()) {
            case ALL -> "";
            case HOME -> "aus " + list(actors);
            case ABROAD -> actors.equals(List.of("US")) ? "außerhalb der USA" : "aus anderen Ländern";
            case PARTNER -> "aus " + countries.dative(worldCase.partner());
            case SALES -> "mit Umsatz " + countries.inside(worldCase.partner().isEmpty() ? tradePlace(actors) : worldCase.partner());
            case SUPPLY -> "mit Lieferanten " + countries.inside(worldCase.partner().isEmpty() ? tradePlace(actors) : worldCase.partner());
            case NAMED -> "in den Meldungen";
            case FROM -> rule.reach().homes().contains("EU") ? "aus Europa"
                    : "aus " + list(rule.reach().homes().stream().sorted().toList());
        };
    }

    /** Export rules concern the United States and China; the trade in question is that with China. */
    private static String tradePlace(List<String> actors) {
        return actors.stream().filter(code -> !code.equals("US")).findFirst().orElse(actors.isEmpty() ? "" : actors.get(0));
    }

    private String list(List<String> codes) {
        List<String> names = codes.stream().map(countries::dative).toList();
        if (names.size() < 2) return names.isEmpty() ? "" : names.get(0);
        return String.join(", ", names.subList(0, names.size() - 1)) + " und " + names.get(names.size() - 1);
    }

    private List<CountryStep> countrySteps(WorldCase worldCase, CaseDirection direction) {
        Map<String, List<Reason>> reasons = new LinkedHashMap<>();
        for (String code : worldCase.actors()) {
            reasons.computeIfAbsent(code, key -> new ArrayList<>())
                    .add(new Reason("Hier spielt der Vorgang.", "", Effect.OPEN, Certainty.PROVEN, List.of()));
        }
        if (!worldCase.partner().isEmpty()) {
            reasons.computeIfAbsent(worldCase.partner(), key -> new ArrayList<>())
                    .add(new Reason("Mit diesem Land läuft der Streit.", "", Effect.OPEN, Certainty.PROVEN, List.of()));
        }
        Set<String> acting = Set.copyOf(reasons.keySet());
        for (CountryRule rule : rules.countries(worldCase.rules())) {
            reasons.computeIfAbsent(rule.country(), key -> new ArrayList<>())
                    .add(new Reason(rule.reason(), "", Effect.OPEN, rule.certainty(), rule.sources()));
        }
        int total = worldCase.reports().size();
        int added = 0;
        for (Map.Entry<String, Integer> named : worldCase.named().entrySet()) {
            boolean known = reasons.containsKey(named.getKey());
            // One passing mention among many reports is no connection.
            if (!known && (added >= NAMED_COUNTRIES || named.getValue() < 2 && total > 3)) continue;
            if (!known) added++;
            String text = "In " + named.getValue() + " von " + total + (total == 1 ? " Meldung" : " Meldungen") + " genannt.";
            reasons.computeIfAbsent(named.getKey(), key -> new ArrayList<>()).add(new Reason(text, "", Effect.OPEN, Certainty.PROVEN, List.of()));
        }
        List<CountryStep> steps = new ArrayList<>();
        reasons.forEach((code, list) -> {
            Certainty certainty = Certainty.GUESS;
            for (Reason reason : list) certainty = certainty.or(reason.certainty());
            steps.add(new CountryStep(code, countries.brief(code), acting.contains(code), worldCase.named().getOrDefault(code, 0), certainty, List.copyOf(list)));
        });
        steps.sort(Comparator.comparing((CountryStep step) -> !step.acting()).thenComparing(CountryStep::certainty)
                .thenComparing(Comparator.comparingInt(CountryStep::named).reversed()));
        return List.copyOf(steps);
    }
}
