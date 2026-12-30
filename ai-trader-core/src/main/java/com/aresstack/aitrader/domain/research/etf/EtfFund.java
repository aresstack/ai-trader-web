package com.aresstack.aitrader.domain.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Replication;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * One share class of an exchange-traded fund with what everybody wants to know first: what it invests in, what it costs and how
 * large it is. What is not known stays {@code null} or UNKNOWN.
 *
 * @param name    the whole name as the fund company writes it
 * @param area    what it invests in; {@code null} for a fund that was only found by a search
 * @param index   the index it follows; empty when not known
 * @param charges ongoing charges in percent a year
 * @param size    assets of the fund
 * @param asOf    the day charges and size are from
 */
public record EtfFund(String isin, String name, EtfArea area, String index, Distribution distribution, Replication replication,
                      BigDecimal charges, Money size, LocalDate asOf) {
    /** Fund companies as their funds begin; the longer name first where one contains the other. */
    private static final List<String> COMPANIES = List.of("iShares", "Vanguard", "Xtrackers", "Amundi", "State Street", "SPDR", "Invesco", "HSBC",
            "UBS", "Deka", "BNP Paribas", "VanEck", "WisdomTree", "L&G", "Franklin", "HANetf", "Global X", "Fidelity", "KraneShares", "Avantis", "EUWAX",
            "Lyxor", "JPMorgan", "First Trust", "Ossiam", "Scalable", "Demo", "Muster");
    /** What tells share classes apart and says nothing about what is inside. */
    private static final Pattern SHARE_CLASS = Pattern.compile("(?iu)\\s*\\((acc|dist|dis|de|usd|eur|a|c|d|[a-z]{3} (acc|dist|dis)|ausschüttend|thesaurierend)\\)"
            + "|\\bUCITS\\b|\\bETF\\b|\\bETC\\b(?=\\s*(\\(|$|securities))|\\bsecurities$|\\b(USD|EUR|JPY|CHF|GBP) (?=(\\(|acc|dis|unhedged|$))"
            + "|\\b(USD|EUR|JPY|CHF|GBP)$|\\b(accumulating|distributing|capitalisation|thesaurierend|ausschüttend|unhedged|acc|dist|dis|INC-USD|DR)\\b|\\b\\d[CD]$|(?<=ETF )A$");
    private static final Pattern GAPS = Pattern.compile("\\s+");

    public EtfFund {
        isin = Objects.requireNonNull(isin, "isin").strip().toUpperCase(Locale.ROOT);
        name = name == null || name.isBlank() ? isin : name.strip();
        index = index == null ? "" : index.strip();
        distribution = distribution == null ? Distribution.UNKNOWN : distribution;
        replication = replication == null ? Replication.UNKNOWN : replication;
    }

    /** The name without what every fund is called ("UCITS ETF") and without the mark of the share class. */
    public String shortName() {
        String text = name.startsWith("State Street SPDR") ? name.substring("State Street ".length()) : name;
        // Taking one mark away can bring the next one to the end.
        for (String before = ""; !before.equals(text); ) {
            before = text;
            text = GAPS.matcher(SHARE_CLASS.matcher(text).replaceAll(" ")).replaceAll(" ").strip();
        }
        return text.isEmpty() ? name : text;
    }

    /** The company behind the fund, as far as its name says so. */
    public Optional<String> company() {
        String lower = name.toLowerCase(Locale.ROOT);
        return COMPANIES.stream().filter(company -> lower.startsWith(company.toLowerCase(Locale.ROOT))).findFirst();
    }

    /** What a person pays a year for an amount, in the currency of the amount. */
    public Optional<Money> chargesFor(Money amount) {
        return charges == null ? Optional.empty() : Optional.of(new Money(amount.amount().multiply(charges).movePointLeft(2), amount.currency()));
    }

    /** Charges, size and kind of the fund as its page states them now; what the page does not say stays as it was. */
    public EtfFund stated(EtfMasterFacts facts) {
        LocalDate day = facts.readAt().atZone(ZoneId.of("Europe/Berlin")).toLocalDate();
        boolean newer = asOf == null || !day.isBefore(asOf);
        if (!newer) return this;
        boolean figures = facts.ongoingCharges() != null || facts.fundVolume() != null;
        return new EtfFund(isin, name.equals(isin) && !facts.name().isEmpty() ? facts.name() : name, area, index.isEmpty() ? facts.benchmark() : index,
                distribution == Distribution.UNKNOWN ? facts.distribution() : distribution,
                replication == Replication.UNKNOWN ? facts.replication() : replication,
                facts.ongoingCharges() == null ? charges : facts.ongoingCharges(), facts.fundVolume() == null ? size : facts.fundVolume(), figures ? day : asOf);
    }
}
