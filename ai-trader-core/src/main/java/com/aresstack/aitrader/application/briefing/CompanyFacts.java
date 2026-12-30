package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.SecurityFundamentals;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Who a company is besides what it does: how large it is, where it sits, who owns it, who runs it and what it owns
 * itself. The names are plain words, whatever the provider calls a thing.
 *
 * @param portrait    what it does, in one sentence; empty when nobody says it
 * @param story       the provider's longer portrait; empty when it says no more than that
 * @param author      who wrote the longer portrait; empty when the provider does not say
 * @param facts       short facts, the most telling first
 * @param contact     address, telephone and the like
 * @param website     address of the company's own page; empty when unknown
 * @param owners      who holds how much of it, the largest first
 * @param management  the people who run it
 * @param supervisors the people who watch over them
 * @param holdings    other companies it owns a part of, the largest part first
 */
public record CompanyFacts(String portrait, String story, String author, List<Fact> facts, List<Fact> contact, String website, List<Share> owners,
                           List<Person> management, List<Person> supervisors, List<Share> holdings) {
    /** @param explanation what the fact says, in plain words; empty where the name says it */
    public record Fact(String name, String value, String explanation) {
    }

    /** @param percent null when the provider names no number */
    public record Share(String name, BigDecimal percent) {
    }

    public record Person(String name, String role) {
    }

    private static final Pattern NUMBER = Pattern.compile("[-−]?\\d[\\d.]*(?:,\\d+)?");
    /** Attributes that are already said under a name of their own, that every window shows above, or that nobody asks for. */
    private static final Set<String> SAID = Set.of("fax", "internet", "land", "branche", "sektor", "isin", "wkn", "symbol");
    private static final List<CompanyFigure> COUNTED = List.of(CompanyFigure.SHARES, CompanyFigure.EMPLOYEES, CompanyFigure.FREE_FLOAT, CompanyFigure.MARKET_VALUE);

    /**
     * @param entry    what the application itself knows about the company; null when it does not know it
     * @param price    today's price; null when unknown
     * @param currency its currency
     */
    public static CompanyFacts of(CompanyFigures figures, CompanyDirectory.Entry entry, BigDecimal price, String currency) {
        SecurityFundamentals latest = figures.latest().orElse(null);
        CompanyProfile profile = latest == null ? CompanyProfile.empty() : latest.profile();
        String industry = entry == null ? "" : entry.industry(), portrait = CompanyPortrait.of(entry, profile), story = CompanyPortrait.whole(profile, portrait);
        List<Fact> facts = new ArrayList<>(), contact = new ArrayList<>();
        add(facts, "Branche", !industry.isBlank() ? industry : !profile.branch().isBlank() ? profile.branch() : profile.sector(), "");
        add(facts, "Land", profile.country(), "");
        worth(facts, figures, profile, price, currency);
        figures.lastReported(CompanyFigure.REVENUE).ifPresent(year -> add(facts, "Umsatz " + year.year(),
                BriefingText.money(year.value(), CompanyFigures.currency(year.unit())), CompanyFigure.REVENUE.explanation()));
        figures.lastReported(CompanyFigure.EMPLOYEES).map(year -> BriefingText.number(year.value(), 0) + " (" + year.year() + ")")
                .or(() -> stated(profile, CompanyFigure.EMPLOYEES)).ifPresent(count -> add(facts, "Mitarbeiter", count, CompanyFigure.EMPLOYEES.explanation()));
        figures.newest(CompanyFigure.SHARES).map(count -> BriefingText.money(count.value(), ""))
                .or(() -> stated(profile, CompanyFigure.SHARES)).ifPresent(count -> add(facts, "Aktien", count, CompanyFigure.SHARES.explanation()));
        figures.newest(CompanyFigure.FREE_FLOAT).map(share -> BriefingText.percent(share.value().doubleValue()))
                .or(() -> stated(profile, CompanyFigure.FREE_FLOAT)).ifPresent(share -> add(facts, "Streubesitz", share, CompanyFigure.FREE_FLOAT.explanation()));
        for (Map.Entry<String, String> attribute : profile.attributes().entrySet()) {
            String name = attribute.getKey().strip();
            switch (name.toLowerCase(Locale.ROOT)) {
                case "kontakt", "adresse", "anschrift" -> add(contact, "Adresse", attribute.getValue(), "");
                case "telefon" -> add(contact, "Telefon", attribute.getValue(), "");
                case "email", "e-mail" -> add(contact, "E-Mail", attribute.getValue(), "");
                case "geschäftsjahr" -> add(facts, "Geschäftsjahr endet am", attribute.getValue(), "An diesem Tag schließt die Firma ihre Bücher für das Jahr.");
                case "wertpapiertyp" -> add(facts, "Aktienart", attribute.getValue(), "Mit einer Stammaktie darfst du auf der Hauptversammlung abstimmen. Mit einer "
                        + "Vorzugsaktie meist nicht, dafür ist ihre Dividende oft etwas höher.");
                case "nennwert" -> add(facts, "Nennwert", attribute.getValue(), "Der Anteil einer Aktie am Grundkapital, der auf dem Papier steht. Mit dem Kurs hat er "
                        + "nichts zu tun.");
                case "marktsegment" -> add(facts, "Marktsegment", attribute.getValue(), "Nach welchen Regeln die Aktie an der Börse gehandelt wird. Am strengsten sind sie "
                        + "im geregelten Markt.");
                default -> {
                    if (!SAID.contains(name.toLowerCase(Locale.ROOT)) && COUNTED.stream().noneMatch(figure -> figure.matches(name))) add(facts, name, attribute.getValue(), "");
                }
            }
        }
        return new CompanyFacts(portrait, story, story.isEmpty() ? "" : CompanyPortrait.author(profile), List.copyOf(facts), List.copyOf(contact), website(profile),
                shares(latest, SecurityFundamentals.OWNERS), people(latest, SecurityFundamentals.MANAGEMENT), people(latest, SecurityFundamentals.SUPERVISORS),
                shares(latest, SecurityFundamentals.HOLDINGS));
    }

    public boolean isEmpty() {
        return portrait.isEmpty() && story.isEmpty() && facts.isEmpty() && contact.isEmpty() && website.isEmpty() && owners.isEmpty() && management.isEmpty() && supervisors.isEmpty() && holdings.isEmpty();
    }

    private static void add(List<Fact> facts, String name, String value, String explanation) {
        if (value != null && !value.isBlank() && !value.strip().matches("[-–]+")) facts.add(new Fact(name, value.replaceAll("\\s+", " ").strip(), explanation));
    }

    /** What the portrait says about a figure that no yearly table names; a bare number becomes readable. */
    private static Optional<String> stated(CompanyProfile profile, CompanyFigure figure) {
        return profile.attributes().entrySet().stream().filter(entry -> figure.matches(entry.getKey().strip())).map(entry -> entry.getValue().strip())
                .map(text -> text.matches("\\d{4,}") ? BriefingText.number(new BigDecimal(text), 0) : text).findFirst();
    }

    /** What all shares together cost: worked out from today's price, else as the provider last named it. */
    private static void worth(List<Fact> facts, CompanyFigures figures, CompanyProfile profile, BigDecimal price, String currency) {
        figures.newest(CompanyFigure.SHARES).filter(count -> price != null && price.signum() > 0 && count.value().signum() > 0)
                .map(count -> BriefingText.money(count.value().multiply(price), currency))
                .or(() -> figures.newest(CompanyFigure.MARKET_VALUE).map(value -> BriefingText.money(value.value(), CompanyFigures.currency(value.unit()))))
                .or(() -> stated(profile, CompanyFigure.MARKET_VALUE))
                .ifPresent(text -> add(facts, "Börsenwert", text, CompanyFigure.MARKET_VALUE.explanation()));
    }

    private static String website(CompanyProfile profile) {
        String named = profile.attributes().entrySet().stream().filter(entry -> entry.getKey().strip().equalsIgnoreCase("Internet")).map(Map.Entry::getValue)
                .findFirst().orElse("").strip();
        if (!named.matches("(?i)(?:https?://)?[\\w.-]+\\.[a-z]{2,}(?:[/?#]\\S*)?")) return "";
        return named.matches("(?i)https?://.*") ? named : "https://" + named;
    }

    private static Stream<List<String>> rows(SecurityFundamentals latest, String title) {
        return latest == null ? Stream.empty() : latest.sections().stream().filter(section -> section.title().equals(title)).limit(1)
                .flatMap(section -> section.rows().stream()).filter(row -> !row.isEmpty() && !row.getFirst().isBlank());
    }

    /** The provider lists them in no telling order; one whose part is not known stands at the end. */
    private static List<Share> shares(SecurityFundamentals latest, String title) {
        return rows(latest, title).map(row -> new Share(row.getFirst().strip(), row.size() < 2 ? null : number(row.get(1))))
                .sorted(Comparator.comparing(Share::percent, Comparator.nullsLast(Comparator.reverseOrder()))).toList();
    }

    private static List<Person> people(SecurityFundamentals latest, String title) {
        return rows(latest, title).map(row -> new Person(row.getFirst().strip(), row.size() < 2 ? "" : row.get(1).strip())).toList();
    }

    private static BigDecimal number(String text) {
        Matcher number = NUMBER.matcher(text);
        return number.find() ? new BigDecimal(number.group().replace(".", "").replace(',', '.').replace('−', '-')) : null;
    }
}
