package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.application.MarketMap.Company;
import com.aresstack.aitrader.application.research.history.HomeMarket;

import java.util.function.Supplier;

/** A company in one of the lists. */
final class ShareRow extends Quoted {
    private Company company;

    /** @param name as the whole program calls it, which is not always what the index does */
    ShareRow(Company company, String name, Supplier<HomeMarket> home) {
        super(company.isin(), name, home);
        this.company = company;
    }

    @Override String type() {
        return "Aktie";
    }

    /** Its country, its lines of business and the indexes it is in. */
    Company company() {
        return company;
    }

    /** The same company in a newer list. */
    void company(Company newer) {
        company = newer;
    }
}
