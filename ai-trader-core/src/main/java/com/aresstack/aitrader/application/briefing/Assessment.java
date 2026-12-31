package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.application.insider.InsiderTally;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalDouble;

/**
 * Three strengths and three weaknesses of a company, each with its evidence. Worked out from the figures by
 * plain rules, so there is always something to read, or written by an advisor from the same figures.
 *
 * @param author the advisor's name; empty when the points follow from the figures alone
 * @param at     when an advisor wrote them; null for computed ones
 */
public record Assessment(List<Point> strengths, List<Point> weaknesses, String author, Instant at) {
    public static final int MOST = 3;

    /** @param evidence the numbers the point stands on */
    public record Point(String text, String evidence) {
        public Point {
            text = text == null ? "" : text.strip();
            evidence = evidence == null ? "" : evidence.strip();
        }
    }

    public Assessment {
        strengths = strengths == null ? List.of() : List.copyOf(strengths);
        weaknesses = weaknesses == null ? List.of() : List.copyOf(weaknesses);
        author = author == null ? "" : author;
    }

    public boolean isEmpty() {
        return strengths.isEmpty() && weaknesses.isEmpty();
    }

    public boolean written() {
        return !author.isEmpty();
    }

    // ── From the figures ──────────────────────────────────────

    private record Weighed(int weight, Point point) {
    }

    static Assessment computed(StockBriefing briefing) {
        List<Weighed> good = new ArrayList<>();
        List<Weighed> bad = new ArrayList<>();
        business(briefing, good, bad);
        valuation(briefing.valuation(), good, bad);
        others(briefing, good, bad);
        price(briefing, good, bad);
        return new Assessment(best(good), best(bad), "", null);
    }

    private static List<Point> best(List<Weighed> points) {
        return points.stream().sorted(Comparator.comparingInt(Weighed::weight).reversed()).limit(MOST).map(Weighed::point).toList();
    }

    private static void business(StockBriefing briefing, List<Weighed> good, List<Weighed> bad) {
        BusinessTrend trend = briefing.business();
        trend.row(BusinessTrend.Kind.REVENUE).filter(row -> row.bars().size() > 1).ifPresent(row -> {
            String evidence = "Umsatz " + row.bars().getFirst().time() + ": " + row.text(row.bars().getFirst().value()) + ", " + row.last().time() + ": " + row.value();
            switch (row.direction()) {
                case STRONG_UP -> good.add(new Weighed(9, new Point("Der Umsatz wächst kräftig", evidence)));
                case UP -> good.add(new Weighed(5, new Point("Der Umsatz wächst", evidence)));
                case DOWN -> bad.add(new Weighed(8, new Point("Der Umsatz schrumpft", evidence)));
                default -> { }
            }
        });
        trend.row(BusinessTrend.Kind.PROFIT).ifPresent(row -> {
            boolean loss = row.last().value().signum() <= 0;
            String evidence = (loss ? "Ergebnis " : "Gewinn ") + row.last().time() + ": " + row.value()
                    + (row.bars().size() > 1 ? ", " + row.bars().getFirst().time() + ": " + row.text(row.bars().getFirst().value()) : "");
            // Some lose money every winter and earn it back in summer.
            if (loss && trend.quarters()) bad.add(new Weighed(6, new Point("Zuletzt ein Quartal mit Verlust", evidence)));
            else if (loss) bad.add(new Weighed(10, new Point("Die Firma macht Verlust", evidence)));
            else if (row.direction() == BusinessTrend.Direction.STRONG_UP) good.add(new Weighed(8, new Point("Der Gewinn steigt kräftig", evidence)));
            else if (row.direction() == BusinessTrend.Direction.DOWN) bad.add(new Weighed(7, new Point("Der Gewinn sinkt", evidence)));
        });
        trend.row(BusinessTrend.Kind.MARGIN).ifPresent(row -> {
            double margin = row.last().value().doubleValue();
            String evidence = "Von 100 Euro Umsatz blieben " + row.last().when() + " " + BriefingText.number(margin, margin < 10 ? 1 : 0) + " Euro Gewinn";
            if (margin >= 15) good.add(new Weighed(7, new Point("Verdient an jedem Euro sehr gut", evidence)));
            else if (margin > 0 && margin < 3) bad.add(new Weighed(6, new Point("Es bleibt kaum etwas hängen", evidence)));
        });
        trend.row(BusinessTrend.Kind.DEBT).ifPresent(row -> {
            String evidence = "Schulden " + row.last().time() + ": " + row.value();
            if (row.word().equals("gering") || row.word().equals("keine")) good.add(new Weighed(5, new Point("Kaum Schulden", evidence)));
            else if (row.word().equals("hoch") || row.word().equals("sehr hoch")) bad.add(new Weighed(row.word().equals("hoch") ? 5 : 8, new Point("Hohe Schulden", evidence)));
        });
        // What has turned round only lately no yearly figure tells.
        BusinessTrend.Lately lately = trend.lately();
        if (!lately.turn().isEmpty()) {
            Point point = new Point(lately.turn().endsWith("Verlust") ? "Zuletzt ein Quartal mit Verlust" : lately.better() && lately.turn().equals("Gewinn") ? "Zuletzt ein Quartal mit Gewinn" : "Zuletzt " + lately.turn(), lately.text());
            (lately.better() ? good : bad).add(new Weighed(lately.better() ? 6 : 8, point));
        }
        List<CompanyFigures.Year> paid = briefing.figures().reported(CompanyFigure.DIVIDEND);
        if (paid.size() >= 4 && rising(paid)) {
            good.add(new Weighed(4, new Point("Hebt die Dividende regelmäßig an", paid.getFirst().year() + " bis " + paid.getLast().year() + " von "
                    + BriefingText.price(paid.getFirst().value(), CompanyFigures.currency(paid.getFirst().unit())) + " auf "
                    + BriefingText.price(paid.getLast().value(), CompanyFigures.currency(paid.getLast().unit())) + " je Aktie")));
        }
    }

    private static boolean rising(List<CompanyFigures.Year> years) {
        for (int i = 1; i < years.size(); i++) if (years.get(i).value().compareTo(years.get(i - 1).value()) < 0) return false;
        return years.getLast().value().compareTo(years.getFirst().value()) > 0;
    }

    private static void valuation(Valuation valuation, List<Weighed> good, List<Weighed> bad) {
        for (Valuation.Measure measure : valuation.measures()) {
            if (measure.kind() == Valuation.Kind.DIVIDEND) continue;
            boolean profit = measure.kind() == Valuation.Kind.EARNINGS;
            String past = measure.usual() == null ? "" : measure.number() + ", üblich waren " + BriefingText.number(measure.usual(), measure.usual().doubleValue() >= 10 ? 0 : 1);
            if (measure.againstPast() == Valuation.Level.CHEAPER) good.add(new Weighed(profit ? 7 : 4, new Point("Günstiger bewertet als üblich", past)));
            else if (measure.againstPast() == Valuation.Level.DEARER) bad.add(new Weighed(profit ? 7 : 4, new Point("Teurer bewertet als üblich", past)));
            else if (measure.againstPeers() == Valuation.Level.CHEAPER || measure.againstPeers() == Valuation.Level.DEARER) {
                boolean cheap = measure.againstPeers() == Valuation.Level.CHEAPER;
                (cheap ? good : bad).add(new Weighed(profit ? 5 : 3, new Point(cheap ? "Günstiger als ähnliche Werte" : "Teurer als ähnliche Werte",
                        measure.number() + ", ähnliche Werte " + BriefingText.number(measure.peers(), measure.peers().doubleValue() >= 10 ? 0 : 1))));
            }
            // Profit and revenue mostly say the same; one line about the price is enough.
            if (measure.againstPast() != Valuation.Level.UNKNOWN || measure.againstPeers() != Valuation.Level.UNKNOWN) break;
        }
    }

    private static void others(StockBriefing briefing, List<Weighed> good, List<Weighed> bad) {
        ReportReactions reactions = briefing.reactions();
        long judged = reactions.reactions().stream().filter(reaction -> reaction.release().surprise() != ReportReactions.Surprise.UNKNOWN).count();
        if (judged >= 4) {
            String evidence = reactions.beats() + " der letzten " + judged + " Berichte waren besser als erwartet";
            if (reactions.beats() >= judged * 0.75) good.add(new Weighed(6, new Point("Übertrifft oft die Erwartungen", evidence)));
            else if (reactions.beats() <= judged * 0.25) bad.add(new Weighed(6, new Point("Enttäuscht oft bei den Zahlen", evidence)));
        }
        reactions.usual().ifPresent(usual -> {
            if (usual >= 8) bad.add(new Weighed(3, new Point("Springt stark nach Quartalszahlen", "Üblich sind ±" + BriefingText.percent(usual) + " am Tag danach")));
        });
        OpinionSummary opinions = briefing.opinions();
        briefing.toTarget(briefing.price(), briefing.currency()).ifPresent(value -> {
            String evidence = "Das Kursziel liegt im Schnitt " + BriefingText.percent(Math.abs(value)) + (value > 0 ? " über" : " unter") + " dem Kurs";
            if (value >= 15) good.add(new Weighed(5, new Point("Analysten sehen Luft nach oben", evidence)));
            else if (value <= -5) bad.add(new Weighed(6, new Point("Analysten sehen den Kurs zu hoch", evidence)));
        });
        InsiderTally insiders = opinions.insiders();
        if (insiders != null && insiders.buyers() >= 2 && insiders.sellers() == 0) good.add(new Weighed(5, new Point("Führungskräfte kaufen selbst", insiders.text())));
    }

    private static void price(StockBriefing briefing, List<Weighed> good, List<Weighed> bad) {
        briefing.range().filter(range -> range.wholeYear(briefing.today())).ifPresent(range -> {
            double below = range.belowHigh(briefing.price());
            if (below >= 30) bad.add(new Weighed(6, new Point("Weit unter dem Jahreshoch", BriefingText.percent(below) + " unter dem Hoch vom " + BriefingText.day(range.highOn(), briefing.today()))));
            else if (below <= 5) good.add(new Weighed(3, new Point("Nahe am Jahreshoch", "Nur " + BriefingText.percent(below) + " unter dem Hoch vom " + BriefingText.day(range.highOn(), briefing.today()))));
        });
    }

    // ── From an advisor ───────────────────────────────────────

    /** What an advisor is asked; the facts follow as {@link BriefingDigest} text. */
    public static final String REQUEST = """
            Nenne drei Stärken und drei Schwächen dieser Firma für einen Privatanleger, der sie nicht kennt.
            Benutze nur die Angaben unten, erfinde nichts dazu und rechne nichts Neues aus. Fehlt etwas, nenne lieber weniger Punkte.
            Schreibe genau so, eine Zeile je Punkt, ohne Einleitung und ohne Schluss:
            + Stärke in höchstens acht einfachen Worten | Beleg mit der Zahl aus den Angaben
            - Schwäche in höchstens acht einfachen Worten | Beleg mit der Zahl aus den Angaben
            """;

    /** Reads an advisor's answer; lines in another form are passed over. Empty when none fits. */
    public static Assessment parse(String answer, String author, Instant at) {
        List<Point> good = new ArrayList<>();
        List<Point> bad = new ArrayList<>();
        for (String line : answer == null ? new String[0] : answer.split("\\R")) {
            String text = line.strip().replaceAll("^\\*+|\\*+$", "").strip();
            if (text.length() < 3) continue;
            char sign = text.charAt(0);
            if (sign != '+' && sign != '-' && sign != '–' && sign != '−') continue;
            String[] parts = text.substring(1).strip().split("\\s*\\|\\s*", 2);
            if (parts[0].isBlank()) continue;
            Point point = new Point(parts[0].replaceAll("\\*\\*", "").replaceAll("\\.$", ""), parts.length > 1 ? parts[1].replaceAll("\\*\\*", "") : "");
            List<Point> into = sign == '+' ? good : bad;
            if (into.size() < MOST) into.add(point);
        }
        return new Assessment(good, bad, author, at);
    }
}
