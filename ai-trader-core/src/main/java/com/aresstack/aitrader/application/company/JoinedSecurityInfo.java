package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.application.port.AnalystRatingsPort;
import com.aresstack.aitrader.application.port.CompanyReportsPort;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.HouseComparison;
import com.aresstack.aitrader.domain.SecurityFundamentals;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Company data for every share from the best source there is: what the company filed itself where an authority has
 * it, the broker's information pages for everything else. Every figure says where it comes from, one source that
 * fails hides nothing of the other, and a company found by its name only counts once its figures agree with those of
 * the broker's page.
 */
public final class JoinedSecurityInfo implements SecurityInfoPort {
    private static final System.Logger LOG = System.getLogger("com.aresstack.aitrader.application.company");
    /** Marks a snapshot that lacks a source which could not be read, so it is completed soon and not after a week. */
    private static final String NOT_READ = " nicht gelesen: ";
    private static final Duration RETRY = Duration.ofHours(1);
    private static final List<String> COMPARED = List.of(FigureNames.REVENUE, FigureNames.NET_INCOME, FigureNames.TOTAL_ASSETS, FigureNames.EQUITY);

    private final SecurityInfoPort pages;
    private final CompanyReportsPort reports;
    private final AnalystRatingsPort ratings;
    private final Clock clock;

    /**
     * @param pages   the broker's information pages about a security
     * @param reports what companies filed themselves; null when there is no such source
     * @param ratings analysts' ratings without the broker's login; null when there is no such source
     */
    public JoinedSecurityInfo(SecurityInfoPort pages, CompanyReportsPort reports, AnalystRatingsPort ratings, Clock clock) {
        this.pages = pages;
        this.reports = reports;
        this.ratings = ratings;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    @Override public boolean authenticated() {
        return pages.authenticated();
    }

    @Override public Optional<Instant> authenticatedSince() {
        return pages.authenticatedSince();
    }

    @Override public boolean partial(SecurityFundamentals snapshot) {
        return snapshot != null && snapshot.available() && snapshot.error() != null && snapshot.error().contains(NOT_READ);
    }

    /** Snapshots from before the sources were joined name no origin; one that lacks a source is tried again after an hour. */
    @Override public boolean incomplete(SecurityFundamentals snapshot) {
        if (snapshot == null || !snapshot.available()) return false;
        if (snapshot.figures().stream().anyMatch(figure -> figure.origin().isEmpty())) return true;
        return partial(snapshot) && snapshot.collectedAt().plus(RETRY).isBefore(clock.instant());
    }

    @Override public boolean mayHoldMore(SecurityFundamentals snapshot) {
        return pages.mayHoldMore(snapshot);
    }

    @Override public boolean mayHoldMore(AnalystOpinions snapshot) {
        return pages.mayHoldMore(snapshot);
    }

    // ── Fundamentals ───────────────────────────────────────────

    @Override public SecurityFundamentals collectFundamentals(String isin) {
        SecurityFundamentals page = page(isin);
        String name = page.available() ? page.name() : "";
        CompanyReportsPort.Reports filed = null;
        String failure = null;
        if (reports != null) {
            try {
                filed = reports.reports(isin, name).orElse(null);
            } catch (RuntimeException unread) {
                failure = reports.label() + NOT_READ + message(unread);
                LOG.log(System.Logger.Level.WARNING, "{0}: {1}", isin, failure);
            }
        }
        if (filed == null) {
            return page.available() ? with(page, named(page), joined(page.error(), failure)) : with(page, page.figures(), joined(page.error(), failure));
        }
        Agreement agreement = Agreement.of(page, filed.figures());
        String note = null;
        if (!filed.certain()) {
            boolean american = isin.toUpperCase(Locale.ROOT).startsWith("US");
            if (agreement.agreeing == 0 && (!american || agreement.compared > 0)) {
                LOG.log(System.Logger.Level.INFO, "{0}: {1} kennt „{2}“, aber keine Zahl stimmt mit der Seite von {3} überein; ein anderes Unternehmen, nicht verwendet.",
                        isin, reports.label(), filed.figures().name(), page.source());
                return page.available() ? with(page, named(page), page.error()) : page;
            }
            if (agreement.agreeing == 0) note = reports.label() + ": über den Firmennamen „" + filed.figures().name() + "“ zugeordnet";
        }
        return join(isin, page, filed.figures(), agreement.shift, joined(joined(page.available() ? page.error() : notRead(page), filed.figures().error()), note));
    }

    private SecurityFundamentals page(String isin) {
        try {
            return pages.collectFundamentals(isin);
        } catch (RuntimeException failure) {
            return new SecurityFundamentals(isin, "", "", clock.instant(), "", "", DataAvailability.ERROR, false, CompanyProfile.empty(),
                    List.of(), List.of(), message(failure));
        }
    }

    /** Null when the pages simply do not know the security; that is no failure once the company's own figures are there. */
    private static String notRead(SecurityFundamentals page) {
        if (page.availability() != DataAvailability.ERROR) return null;
        return (page.source().isEmpty() ? "Informationsseite" : page.source()) + NOT_READ + (page.error() == null ? "Abruf fehlgeschlagen" : page.error());
    }

    /** The page's figures under their common names, each with the page as its origin. */
    private static List<FundamentalFigure> named(SecurityFundamentals page) {
        return named(page, 0);
    }

    private static List<FundamentalFigure> named(SecurityFundamentals page, int shift) {
        // Two rows may turn out to be the same; what the page states first counts, unless it states nothing.
        Map<String, FundamentalFigure> figures = new LinkedHashMap<>();
        for (FundamentalFigure figure : page.figures()) {
            FundamentalFigure common = FigureNames.common(figure);
            FundamentalFigure named = new FundamentalFigure(common.label(), shifted(common.period(), shift), common.value(), common.unit(), common.kind(),
                    common.rawText(), common.origin().isEmpty() ? page.source() : common.origin());
            figures.merge(named.label() + "|" + named.period(), named, (first, second) -> first.present() ? first : second);
        }
        return List.copyOf(figures.values());
    }

    private static String shifted(String period, int shift) {
        if (shift == 0 || !period.matches("(19|20)\\d{2}e?")) return period;
        return (Integer.parseInt(period.substring(0, 4)) + shift) + period.substring(4);
    }

    private static SecurityFundamentals with(SecurityFundamentals page, List<FundamentalFigure> figures, String note) {
        return new SecurityFundamentals(page.isin(), page.wkn(), page.name(), page.collectedAt(), page.source(), page.sourceUrl(),
                page.availability(), page.authenticated(), page.profile(), figures, page.dividends(), page.forecast(), page.sections(), note);
    }

    private SecurityFundamentals join(String isin, SecurityFundamentals page, SecurityFundamentals filed, int shift, String note) {
        List<FundamentalFigure> theirs = page.available() ? named(page, shift) : List.of();
        List<FundamentalFigure> figures = new ArrayList<>();
        Set<String> done = new LinkedHashSet<>();
        for (String label : filed.labels()) {
            done.add(label);
            figures.addAll(row(filed.series(label), theirs.stream().filter(figure -> figure.label().equals(label)).toList()));
        }
        for (FundamentalFigure figure : theirs) if (!done.contains(figure.label())) figures.add(figure);
        CompanyProfile profile = page.available() ? page.profile() : filed.profile();
        Map<String, String> attributes = new LinkedHashMap<>(profile.attributes());
        filed.profile().attributes().forEach(attributes::putIfAbsent);
        profile = new CompanyProfile(profile.name(), profile.description(), profile.sector(),
                profile.branch().isEmpty() ? filed.profile().branch() : profile.branch(), profile.country(), attributes);
        Instant collected = page.available() && page.collectedAt().isBefore(filed.collectedAt()) ? page.collectedAt() : filed.collectedAt();
        return new SecurityFundamentals(isin, page.wkn(), page.available() && !page.name().isEmpty() ? page.name() : filed.name(), collected,
                page.available() ? filed.source() + " und " + page.source() : filed.source(),
                page.available() && !page.sourceUrl().isEmpty() ? page.sourceUrl() : filed.sourceUrl(), DataAvailability.AVAILABLE,
                page.authenticated(), profile, figures, page.dividends().isEmpty() ? filed.dividends() : page.dividends(),
                page.available() ? page.forecast() : DataAvailability.UNAVAILABLE, page.sections(), note);
    }

    /**
     * One row: the company's own years, quarters and current values, and from the page its estimates. When the page
     * already knows a newer year, that year joins if both count alike; otherwise the page's years stand, because a
     * year that is missing at the end would be read as the present.
     */
    private static List<FundamentalFigure> row(List<FundamentalFigure> filed, List<FundamentalFigure> page) {
        List<FundamentalFigure> years = filed.stream().filter(JoinedSecurityInfo::year).toList();
        List<FundamentalFigure> pageYears = page.stream().filter(JoinedSecurityInfo::year).filter(FundamentalFigure::present).toList();
        List<FundamentalFigure> result = new ArrayList<>();
        int newest = years.stream().mapToInt(figure -> Integer.parseInt(figure.period())).max().orElse(0);
        List<FundamentalFigure> newer = pageYears.stream().filter(figure -> Integer.parseInt(figure.period()) > newest).toList();
        if (!newer.isEmpty() && years.stream().anyMatch(FundamentalFigure::present) && !alike(years, pageYears)) {
            result.addAll(pageYears);
        } else {
            result.addAll(newer);
            result.addAll(years);
        }
        filed.stream().filter(figure -> !year(figure)).forEach(result::add);
        page.stream().filter(figure -> !year(figure) && figure.kind() == FundamentalFigure.Kind.ESTIMATE).forEach(result::add);
        return result;
    }

    private static boolean year(FundamentalFigure figure) {
        return figure.kind() == FundamentalFigure.Kind.HISTORICAL && figure.period().matches("(19|20)\\d{2}");
    }

    /** Whether two rows state the same thing: at least one common year, and every common year agrees. */
    private static boolean alike(List<FundamentalFigure> one, List<FundamentalFigure> two) {
        int common = 0;
        for (FundamentalFigure figure : one) {
            for (FundamentalFigure other : two) {
                if (!figure.period().equals(other.period()) || !figure.present()) continue;
                if (!agree(figure, other)) return false;
                common++;
            }
        }
        return common > 0;
    }

    /** Equal within three percent, or within what the coarser of the two was rounded to. */
    private static boolean agree(FundamentalFigure one, FundamentalFigure two) {
        if (!one.present() || !two.present() || !unit(one).equals(unit(two))) return false;
        double first = one.baseValue().doubleValue();
        double second = two.baseValue().doubleValue();
        double tolerance = Math.max(0.03 * Math.max(Math.abs(first), Math.abs(second)), Math.max(rounding(one), rounding(two)));
        return Math.abs(first - second) <= tolerance;
    }

    private static double rounding(FundamentalFigure figure) {
        BigDecimal value = figure.value();
        if (value.signum() == 0 || value.scale() <= 0) return 0;
        double scale = figure.baseValue().doubleValue() / value.doubleValue();
        return 0.5 * Math.pow(10, -value.scale()) * scale;
    }

    private static String unit(FundamentalFigure figure) {
        return figure.unit().replace("Mrd.", "").replace("Mio.", "").replace("Tsd.", "").strip();
    }

    /**
     * How the main figures of both sources compare, and by how many years the page counts a fiscal year apart: a year
     * ending in January carries the number of the year before with some providers.
     */
    private record Agreement(int compared, int agreeing, int shift) {
        static Agreement of(SecurityFundamentals page, SecurityFundamentals filed) {
            Agreement best = new Agreement(0, 0, 0);
            if (!page.available()) return best;
            for (int shift : new int[]{0, 1, -1}) {
                int compared = 0;
                int agreeing = 0;
                for (FundamentalFigure figure : named(page, shift)) {
                    if (!COMPARED.contains(figure.label()) || !year(figure) || !figure.present()) continue;
                    FundamentalFigure own = filed.figure(figure.label(), figure.period()).orElse(null);
                    if (own == null || !own.present() || !unit(own).equals(unit(figure))) continue;
                    compared++;
                    if (agree(own, figure)) agreeing++;
                }
                if (agreeing > best.agreeing || best.compared == 0) best = new Agreement(compared, agreeing, agreeing == 0 ? 0 : shift);
            }
            return best;
        }
    }

    // ── Analysts ───────────────────────────────────────────────

    /** The broker's single ratings when they can be read; otherwise the numbers of a service that needs no login. */
    @Override public AnalystOpinions collectAnalysts(String isin) {
        AnalystOpinions page;
        try {
            page = pages.collectAnalysts(isin);
        } catch (RuntimeException failure) {
            page = new AnalystOpinions(isin, "", clock.instant(), "", "", DataAvailability.ERROR, false, null, List.of(), message(failure));
        }
        if (ratings == null || page.available() && (!page.ratings().isEmpty() || page.provider().isPresent())) return page;
        AnalystOpinions other;
        try {
            other = ratings.ratings(isin, page.name()).orElse(null);
        } catch (RuntimeException failure) {
            return with(page, joined(page.error(), ratings.label() + NOT_READ + message(failure)));
        }
        if (other == null || !other.available()) return page;
        String reason = page.availability() == DataAvailability.LOGIN_REQUIRED && page.error() == null
                ? "Einzelne Bewertungen mit Kurszielen zeigt comdirect nach der Anmeldung" : page.error();
        return new AnalystOpinions(isin, other.name().isEmpty() ? page.name() : other.name(), other.collectedAt(), other.source(), other.sourceUrl(),
                DataAvailability.AVAILABLE, false, other.providerConsensus(), other.ratings(), page.sections(), joined(other.error(), reason));
    }

    @Override public AnalystReport collectReport(String isin, AnalystRating rating) {
        return pages.collectReport(isin, rating);
    }

    @Override public HouseComparison compareHouses(String isin, AnalystRating rating) {
        return pages.compareHouses(isin, rating);
    }

    @Override public Duration pause() {
        return pages.pause();
    }

    private static AnalystOpinions with(AnalystOpinions page, String note) {
        return new AnalystOpinions(page.isin(), page.name(), page.collectedAt(), page.source(), page.sourceUrl(), page.availability(),
                page.authenticated(), page.providerConsensus(), page.ratings(), page.sections(), note);
    }

    private static String joined(String one, String two) {
        if (one == null || one.isBlank()) return two == null || two.isBlank() ? null : two;
        return two == null || two.isBlank() ? one : one + " · " + two;
    }

    private static String message(RuntimeException failure) {
        return failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage().strip();
    }
}
