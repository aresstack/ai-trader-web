package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.research.screener.CompanyPageFigures;
import com.aresstack.aitrader.application.research.screener.StockFiguresPort;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.research.screener.StockFigures;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The figures of the US companies for a screener, read from their reports in the same way as for the page about a single
 * company. A few answers of the SEC name the newest balance of every company at once, so only those are read that have
 * reported since. Needs neither a key nor a contact.
 */
public final class SecMarketFigures implements StockFiguresPort {
    static final String SOURCE = "SEC EDGAR";
    private static final System.Logger LOG = System.getLogger("com.aresstack.aitrader.adapter.sec");
    private static final String RESOURCE = "us-figures.tsv";
    private static final StockSectors SECTORS = new StockSectors();
    /** How many shares one receipt stands for, with the companies from abroad that are in the American indexes as receipts. */
    private static final Map<String, Integer> PER_RECEIPT = Map.of("USN070592100", 1, "US7223041028", 4);
    /** Days this close are the end of the same period. */
    private static final int SAME_PERIOD = 20;
    /** By then a US company has reported again: a quarter within forty days, a year within sixty. */
    private static final int OVERDUE = 155;
    /** So many companies in a row that cannot be read mean that the SEC does not answer any more. */
    private static final int GIVE_UP = 3;

    /** Every share of one company, e.g. those with and without a vote. */
    private record Shares(SecDirectory.Company company, List<String> isins) {
    }

    private final SecHttp.Transport transport;
    private final SecDirectory directory;
    private final Clock clock;

    public SecMarketFigures(SecHttp http, Clock clock) {
        this(http::get, clock);
    }

    SecMarketFigures(SecHttp.Transport transport, Clock clock) {
        this.transport = transport;
        this.directory = new SecDirectory(transport, () -> false);
        this.clock = clock;
    }

    @Override public Map<String, StockFigures> shipped() {
        Map<String, StockFigures> result = new LinkedHashMap<>();
        try (InputStream stream = SecMarketFigures.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) return Map.of();
            BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (!line.isBlank() && !line.startsWith("#")) {
                    StockFigures figures = SecFigureRows.read(line, SOURCE);
                    result.put(figures.isin(), figures);
                }
            }
        } catch (IOException unreadable) {
            throw new IllegalStateException(RESOURCE + " ist nicht lesbar.", unreadable);
        }
        return result;
    }

    @Override public void load(Collection<String> isins, Map<String, StockFigures> known, Consumer<StockFigures> found) {
        Map<String, Shares> companies = new LinkedHashMap<>();
        for (String isin : isins) {
            company(isin).ifPresent(company -> companies.computeIfAbsent(company.cik(), any -> new Shares(company, new ArrayList<>())).isins().add(isin));
        }
        if (companies.isEmpty()) return;
        SecFilings filings = new SecFilings(transport, clock);
        Map<String, LocalDate> balances = filings.newestBalances();
        boolean read = false;
        IllegalStateException unread = null;
        int failed = 0;
        for (Shares shares : companies.values()) {
            SecDirectory.Company company = shares.company();
            try {
                List<String> due = shares.isins().stream().filter(isin -> reportedSince(company, known.get(isin), balances, filings)).toList();
                if (due.isEmpty()) continue;
                filings.of(company).ifPresent(filed -> due.forEach(isin -> figures(isin, filed).ifPresent(found)));
                read = true;
                failed = 0;
            } catch (IllegalStateException failure) {
                LOG.log(System.Logger.Level.INFO, "Geschäftszahlen von {0} nicht gelesen: {1}", company.ticker(), failure.getMessage());
                unread = failure;
                if (++failed == GIVE_UP) break;
            }
        }
        if (unread != null && (!read || failed == GIVE_UP)) throw unread;
    }

    private Optional<SecDirectory.Company> company(String isin) {
        Optional<SecDirectory.Company> share = directory.byIsin(isin);
        // Companies with their seat abroad have no US ISIN; the classification names their ticker symbol.
        return share.isPresent() ? share : SECTORS.find(isin).map(StockSectors.Classified::symbol).filter(symbol -> !symbol.isEmpty()).flatMap(directory::byTicker);
    }

    private boolean reportedSince(SecDirectory.Company company, StockFigures known, Map<String, LocalDate> balances, SecFilings filings) {
        if (known == null || known.asOf() == null) return true;
        LocalDate balance = balances.get(company.cik()), same = known.asOf().plusDays(SAME_PERIOD);
        if (balance != null && balance.isAfter(same)) return true;
        // Reports filed together with a subsidiary may stand under its number; the company's own list names them too.
        boolean elsewhere = balance == null || balance.isBefore(known.asOf().minusDays(SAME_PERIOD));
        if (!elsewhere && known.asOf().plusDays(OVERDUE).isAfter(LocalDate.now(clock))) return false;
        return filings.newestPeriod(company).filter(period -> period.isAfter(same)).isPresent();
    }

    private Optional<StockFigures> figures(String isin, SecFilings.Filed filed) {
        Integer behind = PER_RECEIPT.get(isin);
        // Without the ISIN of the receipt the numbers per share are those of the shares behind it.
        SecurityFundamentals page = new SecurityFundamentals(behind == null ? isin : "", "", "", clock.instant(), SOURCE, "", DataAvailability.AVAILABLE, false,
                null, filed.figures().figures(), List.of(), null);
        Optional<StockFigures> read = CompanyPageFigures.of(page, CurrencyRates.none(), () -> { });
        return behind == null ? read : read.map(share -> new StockFigures(isin, share.currency(), share.asOf(), share.shares() / behind, share.marketCap(), share.netIncome(),
                share.revenue(), share.netIncomeGrowth(), share.revenueGrowth(), share.dividend() * behind, share.equity(), share.source()));
    }
}
