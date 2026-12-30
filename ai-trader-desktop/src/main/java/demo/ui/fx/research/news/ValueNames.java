package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.events.CompanyNames;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.search.InstrumentDirectory;
import com.aresstack.aitrader.application.search.KnownInstrument;
import com.aresstack.aitrader.domain.Instrument;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/** What people call the security with an ISIN; empty when nobody has a name for it, because an ISIN alone tells nobody anything. */
final class ValueNames implements Function<String, Optional<String>> {
    private final Companies companies;
    private final Supplier<InstrumentDirectory> directory;
    /** A search asks for the names in thousands of reports, and most of them are about the same few hundred companies. */
    private final Map<String, Optional<String>> known = new ConcurrentHashMap<>();

    /** @param directory read when the first name is asked for that is not among the companies */
    ValueNames(Companies companies, Supplier<InstrumentDirectory> directory) {
        this.companies = companies;
        this.directory = directory;
    }

    @Override public Optional<String> apply(String isin) {
        return known.computeIfAbsent(isin, this::find);
    }

    private Optional<String> find(String isin) {
        return companies.find(isin).map(Company::name).or(() -> directory.get().byIsin(isin).map(KnownInstrument::name))
                .or(() -> StoryValues.invented(isin).map(Instrument::name))
                .map(CompanyNames::shortName).filter(name -> !name.isBlank());
    }
}
