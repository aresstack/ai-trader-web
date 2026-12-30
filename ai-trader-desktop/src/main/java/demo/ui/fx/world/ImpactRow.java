package demo.ui.fx.world;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.CaseImpact.CompanyStep;
import com.aresstack.aitrader.application.impact.CaseImpact.IndustryStep;
import com.aresstack.aitrader.application.impact.CaseMoves;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.Effect;
import com.aresstack.aitrader.domain.world.Certainty;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * One line of the table of the shares an event reaches, as plain values: a group, an industry or a share with what its
 * price did since.
 *
 * @param key      stays the same when prices arrive, so what is open and chosen stays so
 * @param effect   null for a group
 * @param company  set for a share
 * @param industry set for an industry
 * @param move     what the share's price did; null when it is not known, or not yet
 * @param average  what the prices of an industry did; null as above
 */
record ImpactRow(Kind kind, String key, String name, Effect effect, Certainty certainty, CompanyStep company, IndustryStep industry,
                 CaseMoves.Move move, CaseMoves.Average average, List<ImpactRow> children) {
    enum Kind { GROUP, INDUSTRY, COMPANY, NOTE }

    static final String CHOSEN = "chosen", OWN = "own", NAMED = "named", AMERICAN = "us", EUROPEAN = "eu";
    /** Said by the group already, so the line of an industry need not repeat it. */
    private static final Map<String, Set<String>> SAID = Map.of(AMERICAN, Set.of("aus den USA"), EUROPEAN, Set.of("außerhalb der USA", "aus Europa"));
    /** Of the shares the reports name; more than these are passing mentions. */
    private static final int MOST_NAMED = 12;

    /**
     * The whole table, the user's own shares first.
     *
     * @param reaction  the moves since the chosen moment; null until they are read
     * @param ownShares how many shares the user holds or watches
     * @param about     the one share the list of events is about; null for none
     */
    static List<ImpactRow> of(CaseImpact impact, CaseMoves.Reaction reaction, int ownShares, CompanyStep about) {
        List<ImpactRow> groups = new ArrayList<>();
        if (about != null && impact.own().stream().noneMatch(step -> step.company().isin().equals(about.company().isin()))) {
            groups.add(group(CHOSEN, "Gewählter Wert", List.of(company(CHOSEN, about, reaction))));
        }
        List<ImpactRow> own = impact.own().stream().map(step -> company(OWN, step, reaction)).toList();
        groups.add(group(OWN, "Deine Werte", own.isEmpty() ? List.of(note(OWN, ownShares == 0 ? "Watchlist und Depot sind noch leer"
                : ownShares == 1 ? "Dein Wert ist nicht betroffen" : "Keiner deiner " + ownShares + " Werte ist betroffen")) : own));
        List<ImpactRow> named = impact.companies().stream().filter(step -> !step.own() && step.named() > 0)
                .sorted(Comparator.comparingInt(CompanyStep::named).reversed()).limit(MOST_NAMED).map(step -> company(NAMED, step, reaction)).toList();
        if (!named.isEmpty()) groups.add(group(NAMED, "In den Meldungen genannt", named));
        List<ImpactRow> american = industries(AMERICAN, impact, reaction, Company::american);
        if (!american.isEmpty()) groups.add(group(AMERICAN, "US-Branchen", american));
        List<ImpactRow> european = industries(EUROPEAN, impact, reaction, company -> !company.american());
        if (!european.isEmpty()) groups.add(group(EUROPEAN, "Branchen in Europa", european));
        return List.copyOf(groups);
    }

    private static List<ImpactRow> industries(String group, CaseImpact impact, CaseMoves.Reaction reaction, Predicate<Company> here) {
        List<ImpactRow> rows = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (IndustryStep step : impact.industries()) {
            // Whoever the reports name has a group of its own.
            if (step.industry() == null && step.companies().stream().allMatch(company -> impact.company(company.isin())
                    .map(found -> found.named() > 0).orElse(false))) continue;
            List<Company> members = step.companies().stream().filter(here).toList();
            String key = group + ":" + (step.industry() == null ? "" : step.industry().code()) + ":" + step.scope() + ":" + step.effect();
            if (members.isEmpty() || !keys.add(key)) continue;
            List<ImpactRow> companies = new ArrayList<>();
            for (Company company : members) {
                Optional<CompanyStep> reached = impact.company(company.isin());
                reached.ifPresent(found -> companies.add(company(key, found, reaction)));
            }
            rows.add(new ImpactRow(Kind.INDUSTRY, key, title(group, step, impact.industries()), step.effect(), step.certainty(), null, step, null,
                    reaction == null ? null : reaction.average(members), List.copyOf(companies)));
        }
        return rows;
    }

    /** "Autohersteller" below "US-Branchen" instead of "Autohersteller aus den USA", unless that leaves two lines of one name. */
    private static String title(String group, IndustryStep step, List<IndustryStep> all) {
        boolean said = SAID.getOrDefault(group, Set.of()).contains(step.scope());
        return said && all.stream().filter(other -> other.label().equals(step.label())).count() == 1 ? step.label() : step.title();
    }

    private static ImpactRow company(String group, CompanyStep step, CaseMoves.Reaction reaction) {
        return new ImpactRow(Kind.COMPANY, group + "/" + step.company().isin(), step.company().name(), step.effect(), step.certainty(), step, null,
                reaction == null ? null : reaction.of(step.company(), step.effect()), null, List.of());
    }

    private static ImpactRow group(String key, String name, List<ImpactRow> children) {
        return new ImpactRow(Kind.GROUP, key, name, null, null, null, null, null, null, List.copyOf(children));
    }

    private static ImpactRow note(String group, String text) {
        return new ImpactRow(Kind.NOTE, group + "/", text, null, null, null, null, null, null, List.of());
    }

    /** The first line worth reading: an own share, else a named one, else the first industry. */
    static Optional<ImpactRow> first(List<ImpactRow> groups) {
        for (ImpactRow group : groups) {
            for (ImpactRow row : group.children()) if (row.kind() != Kind.NOTE) return Optional.of(row);
        }
        return Optional.empty();
    }

    static Optional<ImpactRow> find(List<ImpactRow> rows, String key) {
        for (ImpactRow row : rows) {
            if (row.key().equals(key)) return Optional.of(row);
            Optional<ImpactRow> below = find(row.children(), key);
            if (below.isPresent()) return below;
        }
        return Optional.empty();
    }

    /** The line of a share, the one in the first group it stands in. */
    static Optional<ImpactRow> findCompany(List<ImpactRow> rows, String isin) {
        for (ImpactRow row : rows) {
            if (row.company() != null && row.company().company().isin().equals(isin)) return Optional.of(row);
            Optional<ImpactRow> below = findCompany(row.children(), isin);
            if (below.isPresent()) return below;
        }
        return Optional.empty();
    }

    /** The same groups with everything inside them in another order. */
    static List<ImpactRow> sorted(List<ImpactRow> groups, Comparator<ImpactRow> order) {
        return groups.stream().map(group -> group.with(inside(group.children(), order))).toList();
    }

    private static List<ImpactRow> inside(List<ImpactRow> rows, Comparator<ImpactRow> order) {
        return rows.stream().sorted(order).map(row -> row.children().isEmpty() ? row : row.with(inside(row.children(), order))).toList();
    }

    private ImpactRow with(List<ImpactRow> other) {
        return new ImpactRow(kind, key, name, effect, certainty, company, industry, move, average, other);
    }

    // ── What the columns say ────────────────────────────────────

    /** "128,40 $"; empty for an industry and while no price is known. */
    String price() {
        return move == null ? "" : BriefingText.price(BigDecimal.valueOf(move.price()), move.currency());
    }

    Double today() {
        return move == null ? null : move.today();
    }

    /** The move since the chosen moment; the average of its shares for an industry. */
    Double since() {
        return move != null ? move.percent() : average == null ? null : average.percent();
    }

    /** How much better or worse than its industry the share did, in percentage points. */
    Double versusIndustry() {
        return move == null || move.percent() == null || move.industry().percent() == null ? null : move.percent() - move.industry().percent();
    }

    /** "schon gefallen", "kaum bewegt"; empty while no prices are known. */
    String priced() {
        return move == null ? "" : move.verdict().text(effect);
    }

    @Override public String toString() {
        return name;
    }
}
