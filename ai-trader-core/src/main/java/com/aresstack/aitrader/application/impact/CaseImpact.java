package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.Certainty;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.util.List;
import java.util.Optional;

/**
 * The way from an event to single shares ("Wirkungskette"): event, countries, industries, companies, each step with
 * its reason and how sure the connection is. It says what usually follows from an event, not what a price will do.
 *
 * @param assumed   the direction the chain is told for
 * @param reported  true when that is where the reports say the event is heading, false when it is an assumption
 * @param countries the acting ones first
 * @param industries the surest first
 * @param companies the user's own first, then the surest and best known
 */
public record CaseImpact(WorldCase worldCase, CaseDirection assumed, boolean reported, List<CountryStep> countries,
                         List<IndustryStep> industries, List<CompanyStep> companies) {
    /**
     * @param part    set when the reason concerns only a part of a company's business, naming that part
     * @param sources where it was read; empty for a guess and for what the event's own reports say
     */
    public record Reason(String text, String part, Effect effect, Certainty certainty, List<Source> sources) {
        public Reason {
            part = part == null ? "" : part;
            sources = List.copyOf(sources);
        }
    }

    /**
     * @param code   ISO code, or {@link com.aresstack.aitrader.application.world.HeadlinePlaces#EURO_AREA}
     * @param acting true for the countries the event is about
     * @param named  how many of its reports name the country
     */
    public record CountryStep(String code, String name, boolean acting, int named, Certainty certainty, List<Reason> reasons) {
    }

    /**
     * @param industry  null for a group that is not an industry, e.g. all companies with large sales in China
     * @param label     "Autohersteller", "Firmen"
     * @param scope     which of them, "aus den USA", "mit Umsatz in China"; empty for all
     * @param companies its companies in the list, the best known first
     */
    public record IndustryStep(Industry industry, String label, String scope, Effect effect, Certainty certainty,
                               List<Reason> reasons, List<Company> companies) {
        /** How many of them are American shares. */
        public long american() {
            return companies.stream().filter(Company::american).count();
        }

        /** "Autohersteller außerhalb der USA". */
        public String title() {
            return scope.isEmpty() ? label : label + " " + scope;
        }
    }

    /**
     * @param own       true for a share the user holds or watches
     * @param certainty how sure the event reaches this company: proven when its reports name it or a published figure
     *                  ties it to the country
     * @param reasons   the strongest first
     * @param named     how many of the event's reports name it
     */
    public record CompanyStep(Company company, boolean own, Effect effect, Certainty certainty, List<Reason> reasons, int named) {
    }

    public List<CompanyStep> own() {
        return companies.stream().filter(CompanyStep::own).toList();
    }

    /** The industries with American shares in them. */
    public List<IndustryStep> american() {
        return industries.stream().filter(step -> step.american() > 0).toList();
    }

    public Optional<CompanyStep> company(String isin) {
        return companies.stream().filter(step -> step.company().isin().equals(isin)).findFirst();
    }
}
