package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.HouseComparison;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.OtherCall;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.stream.IntStream;

/**
 * What invented research houses say about the demo companies: a call of each house on each company, the reason behind it
 * and how often the house was right. Some calls are old, one house has hardly any forecasts and another is not counted
 * at all, so that every way a rating can look is seen without a login.
 */
final class DemoAnalysts {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final int MOST_OTHERS = 5;

    /**
     * @param full      the name as a report writes it out
     * @param days      how many days ago it gave its call
     * @param words     its own words for buy, hold and sell
     * @param forecasts how many of its forecasts are counted; null when nobody counts them
     * @param rate      percent of them that came true
     */
    private record House(String name, String full, int days, List<String> words, Integer forecasts, Integer rate) {
    }

    private static final List<String> GERMAN = List.of("Kaufen", "Halten", "Verkaufen"), ENGLISH = List.of("Overweight", "Neutral", "Underweight");
    private static final List<House> HOUSES = List.of(new House("Demo Research Nord", "Demo Research Nord GmbH", 3, GERMAN, 214, 62),
            new House("Demo Research Süd", "Demo Research Süd GmbH", 12, GERMAN, 96, 48), new House("Bankhaus Beispiel", "Bankhaus Beispiel & Söhne", 21, GERMAN, 58, 71),
            new House("Musterbank", "Musterbank Research", 30, ENGLISH, 131, 55), new House("Analyse-Kontor Demo", "Analyse-Kontor Demo", 39, GERMAN, 6, 83),
            new House("Probe Securities", "Probe Securities Ltd.", 74, ENGLISH, 24, 67), new House("Erfunden & Partner", "Erfunden & Partner KG", 221, GERMAN, 172, 39),
            new House("Beispiel Capital", "Beispiel Capital Markets", 118, ENGLISH, null, null));

    private final Function<DemoCompanies.Company, BigDecimal> price;

    /** @param price today's price of a company */
    DemoAnalysts(Function<DemoCompanies.Company, BigDecimal> price) {
        this.price = price;
    }

    /** The calls on a company, the newest first. */
    List<AnalystRating> ratings(DemoCompanies.Company company, LocalDate today) {
        return IntStream.range(0, HOUSES.size()).mapToObj(house -> rating(company, house, today))
                .sorted(Comparator.comparing(AnalystRating::date).reversed()).toList();
    }

    private AnalystRating rating(DemoCompanies.Company company, int number, LocalDate today) {
        House house = HOUSES.get(number);
        int index = index(company), opinion = opinion(index, number);
        BigDecimal target = target(company, opinion, number);
        // Now and then a house changes its mind by one step, and now and then it looks at a company for the first time.
        int change = Math.floorMod(index * 3 + number * 5, 7), before = change == 0 && opinion > 0 ? opinion - 1 : change == 1 && opinion < 2 ? opinion + 1 : opinion;
        boolean first = change == 5;
        // The target moves a little more often than the advice.
        int step = before != opinion ? (opinion < before ? 1 : -1) : Math.floorMod(index + number * 3, 4) - 1;
        BigDecimal earlier = first ? null : step == 0 || step == 2 ? target : round(target.doubleValue() / (1 + 0.07 * step));
        String currency = company.instrument().currency();
        String title = title(house, company, opinion, first ? null : before, target, earlier);
        return new AnalystRating(house.name(), today.minusDays(house.days() + index), advice(opinion), house.words().get(opinion), first ? null : advice(before), target, currency,
                title, first ? com.aresstack.aitrader.domain.Trend.NEW : null, earlier, null, LocalTime.of(7 + number, Math.floorMod(index * 7 + number * 13, 60)),
                "demo://analyse/" + company.instrument().id() + "/" + number);
    }

    private static int opinion(int index, int house) {
        return Math.floorMod(index + house * 2, 5) < 2 ? 0 : Math.floorMod(index + house, 5) == 4 ? 2 : 1;
    }

    private BigDecimal target(DemoCompanies.Company company, int opinion, int house) {
        double factor = opinion == 0 ? 1.15 + house * 0.02 : opinion == 1 ? 1.02 + house * 0.01 : 0.88;
        return round(price.apply(company).doubleValue() * factor);
    }

    private static String title(House house, DemoCompanies.Company company, int opinion, Integer before, BigDecimal target, BigDecimal earlier) {
        String name = company.instrument().name(), words = "„" + house.words().get(opinion) + "“", aim = target.toPlainString() + " " + unit(company);
        if (before == null) return house.name() + " beobachtet " + name + " neu mit " + words + ", Ziel " + aim;
        if (before != opinion) return house.name() + (opinion < before ? " hebt " : " senkt ") + name + " auf " + words + ", Ziel " + aim;
        int moved = target.compareTo(earlier);
        if (moved == 0) return house.name() + " belässt " + name + " auf " + words + ", Ziel " + aim;
        return house.name() + (moved > 0 ? " hebt Ziel für " : " senkt Ziel für ") + name + " auf " + aim + ", " + words;
    }

    // ── The reason behind a call ──────────────────────────────

    AnalystReport report(DemoCompanies.Company company, AnalystRating rating, LocalDate today, Instant now) {
        int number = IntStream.range(0, HOUSES.size()).filter(i -> HOUSES.get(i).name().equals(rating.house())).findFirst()
                .orElseThrow(() -> new NotCovered("Zu dieser Bewertung gibt es keinen Bericht."));
        House house = HOUSES.get(number);
        String disclosure = "Veröffentlichung der Studie: " + rating.date().getDayOfMonth() + "." + rating.date().getMonthValue() + "." + rating.date().getYear()
                + ". Hinweis: Das Haus hält in dieser Demo keine Aktien von " + company.instrument().name() + " und berät die Firma nicht. Auch dieser Hinweis ist erfunden.";
        return new AnalystReport(rating.note(), text(company, opinion(index(company), number)), disclosure, house.full(), rating.date(), rating.time(),
                record(house, others(company, number, today), now), now);
    }

    private static String text(DemoCompanies.Company company, int opinion) {
        String name = company.instrument().name(), branch = company.branch();
        String reason = switch (opinion) {
            case 0 -> "Das Haus sieht " + name + " auf einem guten Weg. Die Nachfrage im Bereich " + branch + " sei zuletzt stärker gewachsen als erwartet, und die Firma "
                    + "verdiene an jedem zusätzlichen Auftrag mehr.\n\nSeine Schätzung für den Gewinn des kommenden Jahres hat das Haus deshalb angehoben. Im Kurs sei das noch "
                    + "nicht enthalten. Ein Risiko sei, dass große Kunden ihre Bestellungen verschieben.";
            case 1 -> name + " liefere ordentliche Zahlen, doch der Kurs habe das Gute schon vorweggenommen, schreibt das Haus. Im Vergleich mit anderen Firmen aus dem Bereich "
                    + branch + " sei die Aktie weder billig noch teuer.\n\nBis zu den nächsten Quartalszahlen fehle ein Grund für deutlich höhere Kurse. Nach unten sichere die "
                    + "gesunde Bilanz ab.";
            default -> "Der Wettbewerb im Bereich " + branch + " werde härter, und " + name + " müsse die Preise senken, warnt das Haus. Die Gewinnschätzungen der meisten "
                    + "Analysten seien zu hoch.\n\nSolange die Kosten schneller steigen als der Umsatz, sei die Aktie zu teuer. Besser werde es erst, wenn das Sparprogramm greift.";
        };
        return reason + "\n\nFirma, Haus und Begründung sind frei erfunden.";
    }

    /** The newest calls of the same house on other companies of the same market. */
    private List<OtherCall> others(DemoCompanies.Company company, int number, LocalDate today) {
        List<DemoCompanies.Company> market = DemoUsCompanies.byIsin(company.isin()).isPresent() ? DemoUsCompanies.all() : DemoCompanies.all();
        int at = market.indexOf(company);
        List<OtherCall> calls = new ArrayList<>();
        for (int i = 1; i <= Math.min(MOST_OTHERS, market.size() - 1); i++) {
            DemoCompanies.Company other = market.get((at + i) % market.size());
            AnalystRating rating = rating(other, number, today);
            calls.add(new OtherCall(rating.date(), other.instrument().name(), other.isin(), rating.recommendation(), rating.targetPrice(), rating.currency(), rating.note(), rating.link()));
        }
        calls.sort(Comparator.comparing(OtherCall::date).reversed());
        return calls;
    }

    // ── How often a house was right ───────────────────────────

    HouseComparison houses(Instant now) {
        return new HouseComparison(HOUSES.stream().filter(house -> house.rate() != null).map(house -> record(house, List.of(), now)).toList(),
                "Eine Prognose zählt als eingetroffen, wenn der Kurs das Ziel innerhalb von zwölf Monaten erreicht hat.");
    }

    private static HouseRecord record(House house, List<OtherCall> others, Instant now) {
        return new HouseRecord(house.name(), house.forecasts(), house.rate() == null ? null : BigDecimal.valueOf(house.rate()), others, now);
    }

    // ── Small things ──────────────────────────────────────────

    private static int index(DemoCompanies.Company company) {
        return DemoCompanies.everywhere().indexOf(company) % 20;
    }

    private static Recommendation advice(int opinion) {
        return opinion == 0 ? Recommendation.BUY : opinion == 1 ? Recommendation.HOLD : Recommendation.SELL;
    }

    private static String unit(DemoCompanies.Company company) {
        return company.instrument().currency().equals("USD") ? "Dollar" : company.instrument().currency().equals("EUR") ? "Euro" : company.instrument().currency();
    }

    /** A price target is a round number. */
    private static BigDecimal round(double value) {
        return BigDecimal.valueOf(value).setScale(value < 40 ? 1 : 0, RoundingMode.HALF_EVEN);
    }
}
