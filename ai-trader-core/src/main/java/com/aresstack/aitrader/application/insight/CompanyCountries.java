package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.MarketGeography;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insight.CountryLink;
import com.aresstack.aitrader.domain.insight.Hypothesis;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * What is known about the countries a company is connected with: what can be read off data the application
 * already holds (the ISIN's country, the provider's company profile and description) and what the user or an
 * assistant entered with a source. Nothing is guessed: a company without an entered site, market or supplier has
 * none here, and the reports say so.
 */
public final class CompanyCountries {
    private final CountryLinkStore store;
    private final Evidence evidence;
    private final Clock clock;
    private volatile HeadlinePlaces places;

    public CompanyCountries(CountryLinkStore store, Evidence evidence, Clock clock) {
        this.store = store;
        this.evidence = evidence;
        this.clock = clock;
    }

    /** Entered links first, then what is read off existing data; one line per company, country and kind. */
    public List<CountryLink> of(Hypothesis.Security security) {
        List<CountryLink> links = new ArrayList<>(store.of(security.subject()));
        for (CountryLink derived : derived(security)) {
            if (links.stream().noneMatch(derived::sameStatement)) links.add(derived);
        }
        return links;
    }

    /** The entered links of any company to the country; derived ones are only known per company. */
    public List<CountryLink> to(String country) {
        return store.to(country);
    }

    /** When the entered links of the company last changed; null when none was ever entered. */
    public Instant changed(Hypothesis.Security security) {
        return store.changed(security.subject());
    }

    public void enter(CountryLink link) {
        if (!link.kind().entered()) {
            throw new IllegalArgumentException(link.kind().label() + " wird aus vorhandenen Daten gelesen und nicht eingetragen.");
        }
        if (link.source().isBlank()) throw new IllegalArgumentException("Ein Länderbezug braucht eine Quelle.");
        store.save(link);
    }

    public void withdraw(String subject, String country, CountryLink.Kind kind) {
        store.retire(subject, country, kind, clock.instant());
    }

    private List<CountryLink> derived(Hypothesis.Security security) {
        List<CountryLink> links = new ArrayList<>();
        Instant now = clock.instant();
        String subject = security.subject();
        if (!security.isin().isEmpty()) {
            MarketGeography.countryOfIsin(security.isin()).ifPresent(country -> links.add(new CountryLink(subject, country.code(),
                    CountryLink.Kind.SEAT, null, MarketGeography.OFFSHORE.equals(country.region())
                    ? "Offshore-Sitz; das Geschäft liegt in der Regel woanders" : "", "ISIN " + security.isin(),
                    CountryLink.Origin.DERIVED, now)));
            Optional<SecurityFundamentals> fundamentals;
            try {
                fundamentals = evidence.fundamentals(security.isin());
            } catch (RuntimeException unavailable) {
                fundamentals = Optional.empty();
            }
            if (fundamentals.isPresent() && fundamentals.get().profile() != null) {
                SecurityFundamentals data = fundamentals.get();
                String source = data.source().isBlank() ? "Unternehmensprofil" : data.source();
                MarketGeography.countryNamed(data.profile().country()).ifPresent(country -> links.add(new CountryLink(subject,
                        country.code(), CountryLink.Kind.PROFILE, null, "", source, CountryLink.Origin.DERIVED, data.collectedAt())));
                for (String code : places().countries(data.profile().description())) {
                    if (code.matches("[A-Z]{2}")) {
                        links.add(new CountryLink(subject, code, CountryLink.Kind.MENTIONED, null, "", source + ", Beschreibung",
                                CountryLink.Origin.DERIVED, data.collectedAt()));
                    }
                }
            }
        }
        return links;
    }

    private HeadlinePlaces places() {
        HeadlinePlaces known = places;
        if (known == null) places = known = HeadlinePlaces.bundled();
        return known;
    }
}
