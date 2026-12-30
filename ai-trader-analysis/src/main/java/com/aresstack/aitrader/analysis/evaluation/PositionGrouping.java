package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.history.ImportSource;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.aresstack.aitrader.domain.trading.history.PositionGroup;

import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Turns imported rows into trade ideas: per account and instrument all buys and sells from the
 * first piece until the position is flat again, with the FIFO assignment of every sale.
 *
 * <p>The turnover overview is the source of the position; rows of the tax detail view describe
 * the same sales again and only contribute their reported tax result. Where an instrument has
 * tax rows only, those are used. Amounts are taken from the file as printed: a difference
 * between a calculated and a reported result is shown and never read as a fee.
 */
final class PositionGrouping {
    static final String HISTORY_INCOMPLETE = "HISTORY_INCOMPLETE";
    static final String INTRADAY_ORDER_UNCLEAR = "INTRADAY_ORDER_UNCLEAR";
    static final String INTENT_UNKNOWN = "INTENT_UNKNOWN";
    static final String AMOUNT_MISSING = "AMOUNT_MISSING";
    static final String TAX_ROW_UNMATCHED = "TAX_ROW_UNMATCHED";
    static final String TAX_RESULT_DIFFERS = "TAX_RESULT_DIFFERS";
    static final String CURRENCY_MIXED = "CURRENCY_MIXED";

    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    /** How far, as a share, a printed price may lie from the booked amount per piece and still be in the same currency. */
    private static final BigDecimal SAME_PRICE = new BigDecimal("0.02");

    private PositionGrouping() {
    }

    /**
     * @param assignments plan id by group id
     */
    static List<PositionGroup> groups(List<ImportedTrade> trades, Map<String, String> assignments) {
        Map<String, List<ImportedTrade>> byPosition = new LinkedHashMap<>();
        for (ImportedTrade trade : trades) {
            byPosition.computeIfAbsent(trade.account() + '|' + key(trade.instrument()), key -> new ArrayList<>()).add(trade);
        }
        Set<String> descendingFiles = descendingFiles(trades);
        List<PositionGroup> groups = new ArrayList<>();
        for (Map.Entry<String, List<ImportedTrade>> position : byPosition.entrySet()) {
            List<ImportedTrade> turnover = position.getValue().stream()
                    .filter(trade -> trade.source().kind() == ImportSource.Kind.TURNOVER_OVERVIEW).toList();
            List<ImportedTrade> tax = position.getValue().stream()
                    .filter(trade -> trade.source().kind() == ImportSource.Kind.TAX_DETAIL).toList();
            boolean fromTax = turnover.isEmpty();
            List<ImportedTrade> ordered = ordered(fromTax ? tax : turnover, descendingFiles, false);
            List<ImportedTrade> taxRows = fromTax ? List.of() : new ArrayList<>(tax);
            groups.addAll(walk(position.getKey(), ordered, taxRows, descendingFiles, assignments));
        }
        groups.sort(Comparator.comparing((PositionGroup group) -> date(group.legs().get(0).trade()))
                .thenComparing(PositionGroup::id));
        return groups;
    }

    /** WKN where the row has one, because both export types carry it; otherwise the ISIN. */
    static String key(InstrumentRef instrument) {
        return !instrument.wkn().isEmpty() ? instrument.wkn() : instrument.key();
    }

    static LocalDate date(ImportedTrade trade) {
        if (trade.tradeDate() != null) return trade.tradeDate();
        if (trade.bookingDate() != null) return trade.bookingDate();
        return trade.taxDate() == null ? LocalDate.MIN : trade.taxDate();
    }

    static Instant time(ImportedTrade trade) {
        return trade.executionTime().map(time -> time.atZone(ZONE).toInstant()).orElse(null);
    }

    /** Start of the trade's day, for ordering and for periods when the file has no time. */
    static Instant dayStart(ImportedTrade trade) {
        return time(trade) != null ? time(trade) : date(trade).atStartOfDay(ZONE).toInstant();
    }

    /** Amount the trade moved as the file states it; without a printed turnover quantity times price. */
    static Optional<BigDecimal> amount(ImportedTrade trade) {
        if (trade.turnover() != null) return Optional.of(trade.turnover().amount().abs());
        if (trade.price() != null) return Optional.of(trade.price().multiply(trade.quantity()));
        return Optional.empty();
    }

    /**
     * Price per piece in the currency of the booked amount: as printed, unless the file quotes it in another currency
     * than it books, as it does for a purchase at a foreign exchange. {@code null} when the file states neither.
     */
    static BigDecimal price(ImportedTrade trade) {
        if (trade.turnover() == null || trade.turnover().signum() == 0) return trade.price();
        BigDecimal booked = trade.turnover().amount().abs().divide(trade.quantity(), MathContext.DECIMAL64);
        if (trade.price() == null) return booked;
        // Costs contained in the amount and rounding move it by little; another currency by more.
        return trade.price().subtract(booked).abs().compareTo(booked.multiply(SAME_PRICE)) <= 0 ? trade.price() : booked;
    }

    static BigDecimal statedCosts(ImportedTrade trade) {
        return trade.costs().map(Money::amount).orElse(BigDecimal.ZERO);
    }

    /** Exports list the newest booking first; such a file's lines of one day run backwards in time. */
    private static Set<String> descendingFiles(List<ImportedTrade> trades) {
        Map<String, ImportedTrade> first = new LinkedHashMap<>();
        Map<String, ImportedTrade> last = new LinkedHashMap<>();
        for (ImportedTrade trade : trades) {
            String file = trade.source().sha256();
            ImportedTrade top = first.get(file);
            if (top == null || trade.sourceLine() < top.sourceLine()) first.put(file, trade);
            ImportedTrade bottom = last.get(file);
            if (bottom == null || trade.sourceLine() > bottom.sourceLine()) last.put(file, trade);
        }
        Set<String> descending = new HashSet<>();
        for (String file : first.keySet()) {
            if (date(first.get(file)).isAfter(date(last.get(file)))) descending.add(file);
        }
        return descending;
    }

    /**
     * Chronological order. Within a day rows with a time come in that order; without one, buys
     * come before sells unless {@code sellsFirst}, and equal rows keep the file's own direction.
     */
    private static List<ImportedTrade> ordered(List<ImportedTrade> trades, Set<String> descendingFiles, boolean sellsFirst) {
        Comparator<ImportedTrade> byDay = Comparator.comparing(PositionGrouping::date);
        Comparator<ImportedTrade> withinDay = (a, b) -> {
            if (a.executionTime().isPresent() && b.executionTime().isPresent()) {
                int byTime = a.executionTime().get().compareTo(b.executionTime().get());
                if (byTime != 0) return byTime;
            } else if (a.side() != b.side()) {
                boolean aFirst = (a.side() == OrderDraft.Side.SELL) == sellsFirst;
                return aFirst ? -1 : 1;
            }
            int line = Integer.compare(a.sourceLine(), b.sourceLine());
            boolean sameFile = a.source().sha256().equals(b.source().sha256());
            return sameFile && descendingFiles.contains(a.source().sha256()) ? -line : line;
        };
        List<ImportedTrade> ordered = new ArrayList<>(trades);
        ordered.sort(byDay.thenComparing(withinDay));
        return ordered;
    }

    private static List<PositionGroup> walk(String positionKey, List<ImportedTrade> ordered, List<ImportedTrade> taxRows,
                                            Set<String> descendingFiles, Map<String, String> assignments) {
        List<PositionGroup> groups = new ArrayList<>();
        Builder builder = null;
        boolean closedBefore = false;
        for (ImportedTrade trade : ordered) {
            if (builder == null) builder = new Builder(positionKey, closedBefore);
            builder.add(trade);
            if (builder.flat()) {
                groups.add(builder.build(taxRows, descendingFiles, assignments));
                builder = null;
                closedBefore = true;
            }
        }
        if (builder != null) groups.add(builder.build(taxRows, descendingFiles, assignments));
        return groups;
    }

    /** Collects the legs of one group while the lots are open. */
    private static final class Builder {
        private final String positionKey;
        private final boolean reentry;
        private final FifoLots lots = new FifoLots();
        private final List<PositionGroup.Leg> legs = new ArrayList<>();
        private final List<FifoLots.Match> matches = new ArrayList<>();
        private final List<Finding> findings = new ArrayList<>();
        private BigDecimal realised = BigDecimal.ZERO;
        private boolean sold;
        /** Whether every sale of the group found its tax result, so the two sums describe the same sales. */
        private boolean allSalesReported = true;

        Builder(String positionKey, boolean reentry) {
            this.positionKey = positionKey;
            this.reentry = reentry;
        }

        boolean flat() {
            return sold && lots.isEmpty();
        }

        void add(ImportedTrade trade) {
            Optional<BigDecimal> amount = amount(trade);
            if (amount.isEmpty()) {
                findings.add(Finding.warning(AMOUNT_MISSING, "Zeile " + trade.sourceLine() + " nennt weder Umsatz noch Kurs; das Ergebnis der Position ist unvollständig."));
            }
            if (trade.side() == OrderDraft.Side.BUY) {
                PositionGroup.Role role = buyRole(trade);
                // Purchase costs the file states apart from the turnover enter the cost basis once.
                lots.buy(trade.id(), time(trade), trade.quantity(), amount.orElse(BigDecimal.ZERO).add(statedCosts(trade)));
                legs.add(new PositionGroup.Leg(trade, role));
                return;
            }
            try {
                FifoLots.Sale sale = lots.sell(trade.id(), trade.quantity());
                matches.addAll(sale.matches());
                realised = realised.add(amount.orElse(BigDecimal.ZERO)).subtract(statedCosts(trade)).subtract(sale.costBasis());
                sold = true;
                legs.add(new PositionGroup.Leg(trade, lots.isEmpty() ? PositionGroup.Role.CLOSING : PositionGroup.Role.PARTIAL_SALE));
            } catch (FifoLots.InsufficientLotsException incomplete) {
                findings.add(Finding.warning(HISTORY_INCOMPLETE, "Zeile " + trade.sourceLine() + ": Verkauf von "
                        + trade.quantity().toPlainString() + " Stück, aber " + incomplete.missing().toPlainString()
                        + " davon ohne importierten Kauf. Der Verkauf wurde keinem Kauflos zugeordnet."));
                legs.add(new PositionGroup.Leg(trade, PositionGroup.Role.UNKNOWN));
            }
        }

        private PositionGroup.Role buyRole(ImportedTrade trade) {
            if (lots.isEmpty()) return reentry && legs.isEmpty() ? PositionGroup.Role.REENTRY_AFTER_CLOSE : PositionGroup.Role.OPENING;
            ImportedTrade previous = null;
            for (PositionGroup.Leg leg : legs) {
                if (leg.trade().side() != OrderDraft.Side.BUY) continue;
                if (!trade.orderId().isEmpty() && trade.orderId().equals(leg.trade().orderId())) {
                    return PositionGroup.Role.PARTIAL_FILL_OF_SAME_ORDER;
                }
                previous = leg.trade();
            }
            if (trade.price() == null) return unknown(trade, "ohne Kurs");
            boolean noReference = trade.orderId().isEmpty() && trade.executionTime().isEmpty();
            if (noReference && previous != null && date(previous).equals(date(trade)) && previous.price() != null
                    && previous.price().compareTo(trade.price()) == 0) {
                // Same day and same price without time or order reference: a partial fill or a second order.
                return unknown(trade, "gleicher Tag und Kurs wie der vorige Kauf, ohne Zeit und Ordernummer");
            }
            BigDecimal average = lots.openCost().divide(lots.openQuantity(), MathContext.DECIMAL64);
            return price(trade).compareTo(average) < 0 ? PositionGroup.Role.BUY_BELOW_COST : PositionGroup.Role.BUY_ABOVE_COST;
        }

        private PositionGroup.Role unknown(ImportedTrade trade, String why) {
            findings.add(Finding.info(INTENT_UNKNOWN, "Zeile " + trade.sourceLine() + ": Absicht des Kaufs bleibt offen (" + why + ")."));
            return PositionGroup.Role.UNKNOWN;
        }

        PositionGroup build(List<ImportedTrade> taxRows, Set<String> descendingFiles, Map<String, String> assignments) {
            ImportedTrade first = legs.get(0).trade();
            String id = "G-" + sha(positionKey + '|' + first.id()).substring(0, 12);
            String currency = currency();
            Optional<Money> reported = reportedTaxResult(taxRows, currency);
            if (reported.isPresent() && allSalesReported && reported.get().amount().compareTo(realised) != 0) {
                findings.add(Finding.info(TAX_RESULT_DIFFERS, "Aus den Umsätzen gerechnet "
                        + realised.toPlainString() + " " + currency + ", steuerlich ausgewiesen " + reported.get().amount().toPlainString()
                        + " " + currency + ". Die Differenz allein belegt keine Gebühr."));
            }
            List<PositionGroup.Variant> variants = variants(descendingFiles, currency);
            String plan = assignments.get(id);
            return new PositionGroup(id, first.account(), first.instrument(), Optional.ofNullable(plan).map(PlanId::new), legs, matches,
                    lots.openLots(), lots.openQuantity(), new Money(realised, currency), reported, variants, findings);
        }

        private String currency() {
            String currency = null;
            for (PositionGroup.Leg leg : legs) {
                if (leg.trade().turnover() == null) continue;
                if (currency == null) currency = leg.trade().turnover().currency();
                else if (!currency.equals(leg.trade().turnover().currency())) {
                    findings.add(Finding.warning(CURRENCY_MIXED, "Die Umsätze der Position lauten auf verschiedene Währungen; die Summe ist nicht belastbar."));
                    break;
                }
            }
            return currency == null ? "EUR" : currency;
        }

        /**
         * Sum of the tax results the file reports for this group's sales. A tax row belongs to a
         * sale only when instrument, quantity and a date agree and no second row competes for it.
         */
        private Optional<Money> reportedTaxResult(List<ImportedTrade> taxRows, String currency) {
            BigDecimal sum = null;
            for (PositionGroup.Leg leg : legs) {
                ImportedTrade sale = leg.trade();
                if (sale.side() != OrderDraft.Side.SELL) continue;
                if (sale.reportedTaxResult().isPresent()) {
                    sum = (sum == null ? BigDecimal.ZERO : sum).add(sale.reportedTaxResult().get().amount());
                    continue;
                }
                if (taxRows.isEmpty()) {
                    allSalesReported = false;
                    continue;
                }
                List<ImportedTrade> candidates = taxRows.stream().filter(row -> row.side() == OrderDraft.Side.SELL
                        && row.quantity().compareTo(sale.quantity()) == 0 && sharesDate(row, sale)).toList();
                long twins = legs.stream().filter(other -> other.trade().side() == OrderDraft.Side.SELL
                        && other.trade().quantity().compareTo(sale.quantity()) == 0 && sharesDate(other.trade(), sale)).count();
                if (candidates.isEmpty() || candidates.size() > twins) {
                    findings.add(Finding.info(TAX_ROW_UNMATCHED, "Zeile " + sale.sourceLine() + ": "
                            + (candidates.isEmpty() ? "keine" : "keine eindeutige") + " Zeile der steuerlichen Detailansicht zu diesem Verkauf."));
                    allSalesReported = false;
                    continue;
                }
                ImportedTrade row = candidates.get(0);
                taxRows.remove(row);
                if (row.reportedTaxResult().isPresent()) {
                    sum = (sum == null ? BigDecimal.ZERO : sum).add(row.reportedTaxResult().get().amount());
                } else {
                    allSalesReported = false;
                }
            }
            return sum == null ? Optional.empty() : Optional.of(new Money(sum, currency));
        }

        private static boolean sharesDate(ImportedTrade a, ImportedTrade b) {
            List<LocalDate> datesA = new ArrayList<>();
            for (LocalDate day : new LocalDate[] {a.tradeDate(), a.bookingDate(), a.taxDate()}) if (day != null) datesA.add(day);
            for (LocalDate day : new LocalDate[] {b.tradeDate(), b.bookingDate(), b.taxDate()}) {
                if (day != null && datesA.contains(day)) return true;
            }
            return false;
        }

        /**
         * Where buys and sells share a day without times, the order is not in the file. Buys are
         * assumed first; when the sells could also have come first, both results are shown.
         */
        private List<PositionGroup.Variant> variants(Set<String> descendingFiles, String currency) {
            Set<LocalDate> unclear = new HashSet<>();
            for (PositionGroup.Leg a : legs) {
                for (PositionGroup.Leg b : legs) {
                    if (a.trade().side() != b.trade().side() && date(a.trade()).equals(date(b.trade()))
                            && (a.trade().executionTime().isEmpty() || b.trade().executionTime().isEmpty())) {
                        unclear.add(date(a.trade()));
                    }
                }
            }
            if (unclear.isEmpty()) return List.of();
            List<ImportedTrade> alternative = ordered(legs.stream().map(PositionGroup.Leg::trade).toList(), descendingFiles, true);
            FifoLots other = new FifoLots();
            BigDecimal result = BigDecimal.ZERO;
            try {
                for (ImportedTrade trade : alternative) {
                    BigDecimal amount = amount(trade).orElse(BigDecimal.ZERO);
                    if (trade.side() == OrderDraft.Side.BUY) {
                        other.buy(trade.id(), time(trade), trade.quantity(), amount.add(statedCosts(trade)));
                    } else {
                        result = result.add(amount).subtract(statedCosts(trade)).subtract(other.sell(trade.id(), trade.quantity()).costBasis());
                    }
                }
            } catch (FifoLots.InsufficientLotsException impossible) {
                // The sells cannot have come first: the day's order follows from the holdings.
                return List.of();
            }
            findings.add(Finding.info(INTRADAY_ORDER_UNCLEAR, "Käufe und Verkäufe am selben Tag ohne Uhrzeit ("
                    + unclear.stream().sorted().map(LocalDate::toString).reduce((a, b) -> a + ", " + b).orElse("")
                    + "): die Reihenfolge steht nicht in der Datei. Gerechnet wird mit Käufen zuerst."));
            return List.of(new PositionGroup.Variant("Käufe vor Verkäufen", new Money(realised, currency)),
                    new PositionGroup.Variant("Verkäufe vor Käufen", new Money(result, currency)));
        }
    }

    static String sha(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
