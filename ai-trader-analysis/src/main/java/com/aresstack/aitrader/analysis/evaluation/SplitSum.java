package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Optional;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Adds up the results of several finished positions in their two parts, so that a report can say how much of its
 * result the prices made and how much the exchange rates. A position without another currency is all price.
 */
final class SplitSum {
    private final String account;
    private final Collection<String> foreign = new TreeSet<>();
    private Books.Split sum = new Books.Split(BigDecimal.ZERO, BigDecimal.ZERO);
    private int left;

    SplitSum(String account) {
        this.account = account;
    }

    /**
     * @param foreign the other currency the position depends on; empty when there is none
     * @param split   its result in two parts; empty when an exchange rate is missing
     */
    void add(BigDecimal result, String foreign, Optional<Books.Split> split) {
        if (foreign.isEmpty()) {
            sum = sum.plus(new Books.Split(result, BigDecimal.ZERO));
        } else if (split.isEmpty()) {
            left++;
        } else {
            this.foreign.add(foreign);
            sum = sum.plus(split.get());
        }
    }

    /** The line of a report that adds up everything it holds; empty while no position depends on another currency. */
    Optional<Finding> whole() {
        if (foreign.isEmpty()) return Optional.empty();
        Finding line = CurrencyNotes.effect(new Money(sum.price(), account), new Money(sum.exchange(), account), foreign);
        return Optional.of(left == 0 ? line : Finding.info(line.code(), line.message() + " " + (left == 1 ? "Eine Position ohne Wechselkurs ist"
                : left + " Positionen ohne Wechselkurs sind") + " darin nicht enthalten."));
    }

    /** The line of a report in which only some positions are known to depend on another currency. */
    Optional<Finding> part(int positions) {
        if (foreign.isEmpty()) return Optional.empty();
        return Optional.of(Finding.info(CurrencyNotes.EFFECT, (positions == 1 ? "Eine Position hängt" : positions + " Positionen hängen")
                + " an einer fremden Währung (" + foreign.stream().map(CurrencyNotes::name).collect(Collectors.joining(", ")) + "): Kurs "
                + CurrencyNotes.signed(new Money(sum.price(), account)) + ", Währung " + CurrencyNotes.signed(new Money(sum.exchange(), account)) + "."));
    }
}
