package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** The markets in three sentences: the region that matters most at this hour first. */
final class MarketPart {
    private enum Region {
        USA("Die Wall Street"), ASIA("Asiens Börsen"), GERMANY("Die Börse in Frankfurt"), EUROPE("Europas Börsen");

        private final String name;

        Region(String name) {
            this.name = name;
        }

        /** "Asiens Börsen legen zu", "die Wall Street legt zu". */
        boolean plural() {
            return this == ASIA || this == EUROPE;
        }
    }

    /** A close this many days before today says nothing about the present any more. */
    private static final int STALE_DAYS = 5;
    private static final String TEN_YEARS = "UST10Y";
    private static final String BUND = "DE10Y";

    private final DailyInputs in;
    private final PartDraft draft = new PartDraft(DailySection.MARKETS);
    private final Map<Region, List<DailyFact>> byRegion = new EnumMap<>(Region.class);
    private final Map<DailyFact, DailyInputs.Market> markets = new LinkedHashMap<>();
    /** What banks quote before the opening, for the regions that have not opened yet. */
    private final Map<Region, List<DailyFact>> ahead = new EnumMap<>(Region.class);

    private MarketPart(DailyInputs in) {
        this.in = in;
    }

    static PartDraft of(DailyInputs in) {
        return new MarketPart(in).draft();
    }

    private PartDraft draft() {
        int weight = 100;
        for (DailyInputs.Market market : in.markets()) {
            Double move = move(market);
            if (move == null || market.session() == null || ChronoUnit.DAYS.between(market.session(), in.today()) > STALE_DAYS) continue;
            DailyFact fact = draft.fact(DailyFact.of(DailySection.MARKETS, market.name(), statement(market, move), weight--)
                    .named(names(market.name())).withFigures(DailyText.level(market.level()), move).from(market.source(), market.at(), "")
                    .shownIn(new DailyPlace(DailyPlace.Window.CHART, market.isin().isEmpty() ? market.name() : market.isin())));
            byRegion.computeIfAbsent(region(market.country()), key -> new ArrayList<>()).add(fact);
            markets.put(fact, market);
            if (market.ahead() == null || in.kind() == DailyKind.EVENING || in.kind() == DailyKind.WEEK) continue;
            DailyInputs.Ahead early = market.ahead();
            String level = DailyText.level(early.level());
            DailyFact quoted = draft.fact(DailyFact.of(DailySection.MARKETS, market.name(), "Vor der Eröffnung " + (Math.abs(early.percent()) < DailyText.STILL
                            ? "steht der " + market.name() + " fast unverändert" : "liegt der " + market.name() + " " + DailyText.percent(early.percent()) + side(early.percent()))
                            + (level.isEmpty() ? "." : " bei " + level + " Punkten."), weight--)
                    .named(names(market.name())).withFigures(level, early.percent()).from(early.source(), early.at(), "").shownIn(fact.place()));
            ahead.computeIfAbsent(region(market.country()), key -> new ArrayList<>()).add(quoted);
        }
        List<DailyFact> rates = rates(weight);
        switch (in.kind()) {
            case MORNING -> read(Region.USA, Region.ASIA, Region.GERMANY);
            case BEFORE_NEW_YORK -> {
                early(Region.USA);
                read(Region.GERMANY, Region.USA);
            }
            case EVENING -> read(Region.USA, Region.GERMANY);
            case WEEK -> {
                read(Region.GERMANY, Region.USA);
                extremes();
            }
        }
        // Three sentences are the markets; interest rates and the dollar fill the third place when it is free.
        if (!rates.isEmpty() && draft.lines().size() < 3) {
            draft.line(rates.size() == 1 ? rates.getFirst().statement() : rates.get(0).statement() + " " + rates.get(1).statement(),
                    rates.size() == 1 ? rates : rates.subList(0, 2), 3);
        }
        return draft;
    }

    private Double move(DailyInputs.Market market) {
        return in.kind() == DailyKind.WEEK ? market.week() : market.percent();
    }

    /** What one index did, e.g. "Der DAX hat gestern 0,6 % verloren und schloss bei 24.318 Punkten." */
    private String statement(DailyInputs.Market market, double move) {
        String name = "Der " + market.name();
        String level = DailyText.level(market.level());
        boolean still = Math.abs(move) < DailyText.STILL;
        if (in.kind() == DailyKind.WEEK) {
            String at = level.isEmpty() ? "." : " und steht bei " + level + " Punkten.";
            return still ? name + " hat sich in dieser Woche kaum bewegt" + at
                    : name + " hat in dieser Woche " + DailyText.percent(move) + (move > 0 ? " gewonnen" : " verloren") + at;
        }
        if (market.running()) {
            String at = level.isEmpty() ? "." : " bei " + level + " Punkten.";
            return still ? name + " steht fast unverändert" + at : name + " liegt " + DailyText.percent(move) + side(move) + at;
        }
        String day = DailyText.past(market.session(), in.today());
        String at = level.isEmpty() ? "." : " und schloss bei " + level + " Punkten.";
        return still ? name + " hat sich " + day + " kaum bewegt" + at
                : name + " hat " + day + " " + DailyText.percent(move) + (move > 0 ? " gewonnen" : " verloren") + at;
    }

    private static String side(double move) {
        return move > 0 ? " im Plus" : " im Minus";
    }

    /** One line for each of the regions, in this order; a region without a price is left out. */
    private void read(Region... regions) {
        for (Region region : regions) {
            List<DailyFact> facts = new ArrayList<>(byRegion.getOrDefault(region, List.of()));
            // Europe is the company Frankfurt is read with.
            if (region == Region.GERMANY) facts.addAll(byRegion.getOrDefault(Region.EUROPE, List.of()).stream().limit(1).toList());
            if (facts.isEmpty()) continue;
            boolean one = facts.size() == 1 || region == Region.GERMANY && !sameDay(facts);
            List<DailyFact> read = new ArrayList<>(facts.subList(0, one ? 1 : Math.min(region == Region.GERMANY ? 2 : 3, facts.size())));
            String text = one ? facts.getFirst().statement() : together(region, read);
            // In the morning Frankfurt is what comes next: how it closed, and where it is heading.
            List<DailyFact> next = in.kind() == DailyKind.MORNING && region == Region.GERMANY ? ahead.getOrDefault(region, List.of()) : List.of();
            if (!next.isEmpty()) {
                read.add(next.getFirst());
                text += " " + next.getFirst().statement();
            }
            draft.line(text, read, rank(region));
        }
    }

    /** What trades next or has just closed comes first; what the reader heard in the last report can go. */
    private int rank(Region region) {
        return switch (in.kind()) {
            case MORNING -> region == Region.ASIA ? 6 : 9;
            case BEFORE_NEW_YORK -> region == Region.GERMANY ? 7 : 5;
            case EVENING, WEEK -> 9;
        };
    }

    /** "Vor der Eröffnung liegt der S&P 500 0,4 % im Plus und der Nasdaq 100 0,6 %." */
    private void early(Region region) {
        List<DailyFact> facts = ahead.getOrDefault(region, List.of());
        if (facts.isEmpty()) return;
        List<DailyFact> read = facts.subList(0, Math.min(3, facts.size()));
        StringBuilder text = new StringBuilder("Vor der Eröffnung ");
        Boolean said = null;
        for (int i = 0; i < read.size(); i++) {
            DailyFact fact = read.get(i);
            boolean still = Math.abs(fact.change()) < DailyText.STILL;
            boolean up = fact.change() > 0;
            if (i > 0) text.append(i == read.size() - 1 ? " und " : ", ");
            text.append(still ? "steht der " : i == 0 ? "liegt der " : "der ").append(fact.subject()).append(' ')
                    .append(still ? "fast unverändert" : DailyText.percent(fact.change()) + (said != null && said == up ? "" : side(fact.change())));
            said = still ? null : (Boolean) up;
        }
        draft.line(text.append('.').toString(), read, 9);
    }

    private boolean sameDay(List<DailyFact> facts) {
        return facts.stream().limit(2).map(markets::get).map(market -> market.session() + " " + market.running()).distinct().count() == 1;
    }

    /** Several indexes in one sentence, e.g. "Die Wall Street hat gestern zugelegt: Der S&P 500 gewann 0,4 %, der Nasdaq 100 1,1 %." */
    private String together(Region region, List<DailyFact> facts) {
        DailyInputs.Market first = markets.get(facts.getFirst());
        boolean running = in.kind() != DailyKind.WEEK && facts.stream().map(markets::get).allMatch(DailyInputs.Market::running);
        LocalDate session = first.session();
        String day = in.kind() == DailyKind.WEEK ? "in dieser Woche" : running && in.kind() == DailyKind.MORNING ? "heute früh" : DailyText.past(session, in.today());
        long up = facts.stream().filter(fact -> fact.change() >= DailyText.STILL).count();
        long down = facts.stream().filter(fact -> fact.change() <= -DailyText.STILL).count();
        String lead;
        if (region == Region.GERMANY) {
            lead = "";
        } else if (running) {
            boolean many = region.plural();
            lead = up == facts.size() ? (many ? " legen " + day + " zu" : " legt zu") : down == facts.size() ? (many ? " geben " + day + " nach" : " gibt nach")
                    : up + down == 0 ? (many ? " bewegen sich " + day + " kaum" : " bewegt sich kaum") : many ? " zeigen " + day + " kein klares Bild" : " zeigt kein klares Bild";
        } else {
            String has = region.plural() ? " haben " : " hat ";
            lead = up == facts.size() ? has + day + " zugelegt" : down == facts.size() ? has + day + " nachgegeben"
                    : up + down == 0 ? has + "sich " + day + " kaum bewegt" : has + day + " kein klares Bild gezeigt";
        }
        StringBuilder text = new StringBuilder();
        String said = "";
        for (int i = 0; i < facts.size(); i++) {
            DailyFact fact = facts.get(i);
            boolean still = Math.abs(fact.change()) < DailyText.STILL;
            String way = still ? "still" : fact.change() > 0 ? "up" : "down";
            boolean start = i == 0;
            boolean frankfurt = start && region == Region.GERMANY;
            text.append(start ? "Der " : i == facts.size() - 1 && region != Region.GERMANY ? " und der " : ", der ").append(markets.get(fact).name());
            String percent = DailyText.percent(fact.change());
            if (running) {
                text.append(still ? " steht fast unverändert" : (start ? " liegt " : " ") + percent + (way.equals(said) ? "" : side(fact.change())));
                if (frankfurt && !fact.level().isEmpty()) text.append(" bei ").append(fact.level()).append(" Punkten");
            } else {
                String when = frankfurt ? " " + day : "";
                text.append(still ? " blieb" + when + " fast unverändert" : (way.equals(said) ? "" : fact.change() > 0 ? " gewann" : " verlor") + when + " " + percent);
                if (frankfurt && !fact.level().isEmpty()) text.append(still ? " bei " + fact.level() + " Punkten" : " auf " + fact.level() + " Punkte");
            }
            said = way;
        }
        text.append('.');
        return lead.isEmpty() ? text.toString() : region.name + lead + ": " + text;
    }

    /** The best and the worst country of the week, when enough of them are known to call them that. */
    private void extremes() {
        List<DailyFact> all = draft.facts().stream().filter(markets::containsKey).sorted(Comparator.comparing(DailyFact::change)).toList();
        if (all.size() < 6) return;
        DailyFact worst = all.getFirst();
        DailyFact best = all.getLast();
        if (best.change() <= 0 || worst.change() >= 0) return;
        draft.line("Am stärksten war der " + best.subject() + " mit " + DailyText.percent(best.change()) + " Plus, am schwächsten der "
                + worst.subject() + " mit " + DailyText.percent(worst.change()) + " Minus.", List.of(best, worst), 4);
    }

    private List<DailyFact> rates(int from) {
        List<DailyFact> read = new ArrayList<>();
        int weight = from;
        for (DailyInputs.Rate rate : in.rates()) {
            Double before = in.kind() == DailyKind.WEEK ? rate.week() : rate.before();
            String then = in.kind() == DailyKind.WEEK ? "vor einer Woche" : "am Tag davor";
            Optional<DailyFact> fact = switch (rate.id().toUpperCase(Locale.ROOT)) {
                case TEN_YEARS, BUND -> {
                    String bonds = rate.id().equalsIgnoreCase(TEN_YEARS) ? "Zehnjährige US-Staatsanleihen" : "Zehnjährige Bundesanleihen";
                    String statement = bonds + " bringen " + DailyText.rate(rate.value()) + " Zinsen"
                            + (before == null || DailyText.rate(before).equals(DailyText.rate(rate.value())) ? "." : ", nach " + DailyText.rate(before) + " " + then + ".");
                    yield Optional.of(DailyFact.of(DailySection.MARKETS, bonds, statement, weight)
                            .named(rate.id().equalsIgnoreCase(TEN_YEARS) ? List.of("US-Staatsanleihen", "US-Anleihen", "Treasuries") : List.of("Bundesanleihen", "Bund"))
                            .withFigures(DailyText.rate(rate.value()), null));
                }
                case DailyInputs.Rate.EURO_DOLLAR -> {
                    String value = DailyText.price(BigDecimal.valueOf(rate.value()), "USD");
                    Double change = before == null || before <= 0 ? null : (rate.value() / before - 1) * 100;
                    String statement = "Der Euro kostet " + value + (change == null || Math.abs(change) < DailyText.STILL ? "."
                            : ", " + DailyText.percent(change) + (change > 0 ? " mehr als " : " weniger als ") + then + ".");
                    yield Optional.of(DailyFact.of(DailySection.MARKETS, "Euro", statement, weight).named(List.of("Dollar", "EUR/USD")).withFigures(value, change));
                }
                default -> Optional.empty();
            };
            if (fact.isEmpty()) continue;
            weight--;
            read.add(draft.fact(fact.get().from(rate.source(), rate.day() == null ? null : rate.day().atStartOfDay(in.zone()).toInstant(), "")));
        }
        return read;
    }

    private static Region region(String country) {
        return switch (country == null ? "" : country) {
            case "US", "CA" -> Region.USA;
            case "DE" -> Region.GERMANY;
            case "JP", "HK", "CN", "KR", "TW", "IN", "AU", "SG", "TH", "ID", "MY" -> Region.ASIA;
            default -> Region.EUROPE;
        };
    }

    /** "S&P 500" is also called S&P, "Nikkei 225" Nikkei: the number at the end is part of the name, not a figure. */
    static List<String> names(String index) {
        List<String> names = new ArrayList<>(List.of(index));
        String word = index.replaceAll("\\s+\\d+$", "");
        if (!word.equals(index) && word.length() >= 3) names.add(word);
        if (index.startsWith("S&P")) names.add("S und P 500");
        if (index.startsWith("Dow Jones")) names.add("Dow");
        if (index.startsWith("Euro Stoxx")) names.addAll(List.of("Eurostoxx 50", "EuroStoxx 50", "Euro Stoxx"));
        return names;
    }
}
