package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.insider.InsiderDeals;
import com.aresstack.aitrader.application.insider.InsiderLedger;
import com.aresstack.aitrader.application.insider.InsiderRow;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insider.InsiderRecord;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/** Works out in the background what the window shows. The stored reports are read again only when there may be others. */
final class InsiderWork {
    /** What only depends on the reports and on the day; the rest goes along with the price. */
    private record Read(String company, List<InsiderRecord> loaded, int round, LocalDate today, InsiderTrades.Result result, InsiderDeals deals) {
    }

    private final Supplier<Optional<InsiderTrades>> trades;
    private final AtomicInteger round = new AtomicInteger();
    private volatile Read read;

    InsiderWork(Supplier<Optional<InsiderTrades>> trades) {
        this.trades = trades;
    }

    /** Something has been read besides what the loader reads, or the company has another symbol now. */
    void anew() {
        round.incrementAndGet();
    }

    InsiderAnswers of(StockBriefing briefing) {
        Instrument company = briefing.subject().company();
        List<InsiderRecord> loaded = briefing.facts().value(BriefingFacts.INSIDERS).orElse(null);
        String id = company == null ? "" : company.id();
        int now = round.get();
        Read known = read;
        if (known == null || !known.company().equals(id) || known.loaded() != loaded || known.round() != now || !known.today().equals(briefing.today())) {
            InsiderTrades.Result result = result(company);
            known = new Read(id, loaded, now, briefing.today(), result, InsiderDeals.of(result.ledger().records(), briefing.today()));
            read = known;
        }
        return new InsiderAnswers(briefing, known.result(), known.deals(), InsiderRow.of(known.deals(), briefing.bars(), briefing.price()));
    }

    /** What is stored, or why there is nothing. */
    private InsiderTrades.Result result(Instrument company) {
        InsiderTrades source = company == null ? null : trades.get().orElse(null);
        if (source == null) return new InsiderTrades.Result(SymbolMatch.none(""), new InsiderLedger(List.of()), NewsSourceState.off(""), "");
        return source.known(company).orElseGet(() -> new InsiderTrades.Result(source.symbolOf(company), new InsiderLedger(List.of()), NewsSourceState.off(""), source.sourceLabel()));
    }
}
