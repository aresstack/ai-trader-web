package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.MarketDays;
import com.aresstack.aitrader.application.impact.CaseImpact.CompanyStep;
import com.aresstack.aitrader.application.impact.CaseImpact.Reason;
import com.aresstack.aitrader.application.impact.CaseMoves;
import com.aresstack.aitrader.application.impact.CaseMoves.Verdict;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.Effect;
import com.aresstack.aitrader.application.impact.WorldImpact;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.Certainty;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * What goes on in the world and which company it helps or hurts: tariffs, interest rates, wars, elections. The events, the way
 * from each of them to a company and what prices did since are those of the window "Weltlage"; a mere guess is no reason here.
 *
 * <p>An event carries an idea by itself only when reports or a published figure tie it to this very company and its price has
 * not answered yet. What everybody has acted on already counts little.
 */
public final class WorldSource implements IdeaSource {
    public static final String ID = "world";
    /** So many events are named for a company on each side; a large one is reached by a dozen. */
    private static final int MOST = 2;
    /** The share has not answered, or not the way its branch did. */
    private static final Set<Verdict> UNANSWERED = EnumSet.of(Verdict.STILL, Verdict.LAGS, Verdict.WAITING);
    /** Words for a branch that was named in the line above; here nothing stands above. */
    private static final Pattern OF_THE_BRANCH = Pattern.compile("(?:Sie|Ihnen|Ihr|Ihre|Ihren|Ihrem|Ihrer) ");

    /**
     * An event that reaches a company.
     *
     * @param why   the surest reason for the effect
     * @param words the reason as a sentence that stands by itself
     * @param move  what the share did since; {@code null} without prices
     */
    private record Touch(WorldCase event, CompanyStep step, Reason why, String words, CaseMoves.Move move) {
        boolean helps() {
            return step.effect() == Effect.HELPS;
        }

        Verdict verdict() {
            return move == null ? Verdict.UNKNOWN : move.verdict();
        }

        boolean carries() {
            return helps() && step.certainty() == Certainty.PROVEN && UNANSWERED.contains(verdict());
        }

        /** What is proven for this company counts more than what usually holds for its branch, and less what prices have followed already. */
        int points() {
            int full = helps() ? step.certainty() == Certainty.PROVEN ? 15 : 10 : step.certainty() == Certainty.PROVEN ? 11 : 7;
            return full + switch (verdict()) {
                case LAGS -> helps() ? 3 : 1;
                case MOVED -> helps() ? -5 : -3;
                case AGAINST -> helps() ? -7 : -4;
                default -> 0;
            };
        }
    }

    private final Supplier<Optional<WorldImpact>> world;

    /** @param world asked anew for every run; empty where nobody follows the world */
    public WorldSource(Supplier<Optional<WorldImpact>> world) {
        this.world = world;
    }

    @Override public String id() {
        return ID;
    }

    @Override public String name() {
        return "Weltlage";
    }

    @Override public String description() {
        return "Vorgänge in der Welt, etwa Zölle oder Zinsen: welcher Firma sie helfen oder schaden, und ob der Kurs darauf schon reagiert hat.";
    }

    @Override public Search begin(IdeaRun run) {
        List<IdeaSecurity> seen = new ArrayList<>();
        return new Search() {
            @Override public void look(IdeaStock stock) {
                seen.add(stock.security());
            }

            @Override public List<Candidate> finish() {
                WorldImpact known = seen.isEmpty() ? null : world.get().orElse(null);
                if (known == null) return List.of();
                List<Candidate> found = new ArrayList<>();
                touched(known, companies(known, seen), run.now()).forEach((security, touches) ->
                        found.add(candidate(security, touches, MarketDays.today(security.market(), run.now()), known.zone())));
                return found;
            }
        };
    }

    /** The securities by the company the impact chain knows them as; others are left out. */
    private static Map<Company, IdeaSecurity> companies(WorldImpact world, List<IdeaSecurity> securities) {
        Map<String, Company> own = new HashMap<>();
        for (WorldImpact.Own share : world.own()) own.put(share.company().isin(), share.company());
        Map<Company, IdeaSecurity> companies = new LinkedHashMap<>();
        for (IdeaSecurity security : securities) {
            Company company = security.isin().isEmpty() ? null : world.companies().find(security.isin()).orElse(own.get(security.isin()));
            if (company != null) companies.put(company, security);
        }
        return companies;
    }

    private static Map<IdeaSecurity, List<Touch>> touched(WorldImpact world, Map<Company, IdeaSecurity> companies, Instant now) {
        Map<IdeaSecurity, List<Touch>> touched = new LinkedHashMap<>();
        for (WorldCase event : world.cases().read().cases()) {
            // Where it is heading has to be reported; an assumption is no reason to buy.
            if (event.state(now) == WorldCase.State.QUIET || event.direction() == CaseDirection.OPEN) continue;
            CaseMoves.Reaction reaction = null;
            for (CompanyStep step : world.chain().reach(event, null, companies.keySet())) {
                Reason why = why(step).orElse(null);
                if (why == null) continue;
                if (reaction == null) reaction = world.reaction(world.moments(event).getFirst().time());
                touched.computeIfAbsent(companies.get(step.company()), key -> new ArrayList<>())
                        .add(new Touch(event, step, why, words(why, step.company(), world), reaction.of(step.company(), step.effect())));
            }
        }
        return touched;
    }

    /** The surest reason why the event helps or hurts the company; empty when it does neither for certain. */
    private static Optional<Reason> why(CompanyStep step) {
        if (step.effect() != Effect.HELPS && step.effect() != Effect.HURTS) return Optional.empty();
        return step.reasons().stream().filter(reason -> reason.effect() == step.effect() && reason.certainty() != Certainty.GUESS).findFirst();
    }

    private static String words(Reason why, Company company, WorldImpact world) {
        if (!why.part().isEmpty()) return "Betrifft nur einen Teil des Geschäfts, " + why.part() + ": " + why.text();
        return OF_THE_BRANCH.matcher(why.text()).lookingAt() ? world.companies().industries().label(company.main()) + ": " + why.text() : why.text();
    }

    private static Candidate candidate(IdeaSecurity security, List<Touch> touches, LocalDate today, ZoneId zone) {
        // The events come with the most reported first; that order stays among equals.
        List<Touch> strongest = touches.stream().sorted(Comparator.comparing(Touch::carries).thenComparingInt(Touch::points).reversed()).toList();
        List<Touch> helps = strongest.stream().filter(Touch::helps).limit(MOST).toList();
        Candidate.Builder idea = !helps.isEmpty() && helps.getFirst().carries() ? Candidate.lead(ID, security, IdeaDirection.RISING, Horizon.WEEKS)
                : Candidate.support(ID, security, IdeaDirection.RISING);
        for (Touch touch : helps) idea.because(reason(touch, today, zone));
        strongest.stream().filter(touch -> !touch.helps()).limit(MOST).forEach(touch -> idea.but(reason(touch, today, zone)));
        return idea.build();
    }

    private static IdeaReason reason(Touch touch, LocalDate today, ZoneId zone) {
        WorldCase event = touch.event();
        String text = event.title() + ": " + event.words(event.direction()) + ". " + touch.words() + since(touch);
        var sources = touch.why().sources();
        String url = !sources.isEmpty() && !sources.getFirst().url().isEmpty() ? sources.getFirst().url() : event.reports().getFirst().url();
        return new IdeaReason(ID, ReasonOrigin.NEWS, text, basis(touch, today, zone), touch.points(), url);
    }

    /** What the share did since, as far as it matters: the comparison is with its market, not with zero. */
    private static String since(Touch touch) {
        boolean helps = touch.helps();
        return switch (touch.verdict()) {
            case MOVED -> " Die Aktie lief seitdem schon " + (helps ? "besser" : "schlechter") + " als der Markt.";
            case STILL -> " Die Aktie lief seitdem etwa wie der Markt.";
            case LAGS -> helps ? " Die Branche ist seitdem gestiegen, diese Aktie noch nicht." : " Die Branche ist seitdem gefallen, diese Aktie noch nicht.";
            case AGAINST -> " Trotzdem lief die Aktie seitdem " + (helps ? "schlechter" : "besser") + " als der Markt.";
            case WAITING, UNKNOWN, BETTER, WORSE -> "";
        };
    }

    private static String basis(Touch touch, LocalDate today, ZoneId zone) {
        WorldCase event = touch.event();
        var sources = touch.why().sources();
        int reports = event.episode().size();
        String told = reports == 1 ? "Eine Meldung" : IdeaText.number(reports, 0) + " Meldungen";
        LocalDate begun = event.begun() == null ? null : event.begun().atZone(zone).toLocalDate();
        CaseMoves.Move move = touch.move();
        return "Weltlage, Zusammenhang " + touch.step().certainty().label() + (sources.isEmpty() ? "" : ", " + sources.getFirst().describe()) + ". " + told
                + (begun == null ? "" : (reports == 1 ? " vom " : " seit ") + IdeaText.day(begun, today)) + "."
                + (move == null || move.percent() == null || move.market().percent() == null ? "" : " Die Aktie seit " + IdeaText.day(move.from(), today) + " "
                + IdeaText.percent(move.percent()) + ", der Markt " + IdeaText.percent(move.market().percent()) + ".");
    }
}
