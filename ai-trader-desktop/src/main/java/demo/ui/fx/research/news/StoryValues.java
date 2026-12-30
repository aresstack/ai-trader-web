package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.events.CompanyNames;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.search.InstrumentDirectory;
import com.aresstack.aitrader.application.search.KnownInstrument;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.DemoMode;
import demo.ui.fx.panel.InstrumentActions;
import javafx.application.Platform;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** The companies a story concerns, by the names people say, and what can be done with them. */
final class StoryValues {
    /** A value as a row shows it. */
    record Value(String isin, String name) {
    }

    private final Companies companies;
    private final InstrumentDirectory directory;
    private final MarketOverview overview;
    private final ResearchServices services;
    private final Executor worker;
    private Consumer<Instrument> onOpen = instrument -> { };

    /** @param worker where a security is looked up at the broker; never the interface thread */
    StoryValues(Companies companies, InstrumentDirectory directory, MarketOverview overview, ResearchServices services, Executor worker) {
        this.companies = companies;
        this.directory = directory;
        this.overview = overview;
        this.services = services;
        this.worker = worker;
    }

    /** What a click on a value does, e.g. makes it the security of all linked windows. */
    void setOnOpen(Consumer<Instrument> handler) {
        onOpen = handler;
    }

    /** The first companies of a story that have a name; an ISIN alone tells nobody anything. */
    List<Value> of(NewsStory story, int most) {
        List<Value> values = new ArrayList<>();
        for (String isin : story.companies()) {
            if (values.size() == most) break;
            name(isin).ifPresent(name -> values.add(new Value(isin, name)));
        }
        return values;
    }

    Optional<String> name(String isin) {
        return companies.find(isin).map(Company::name).or(() -> directory.byIsin(isin).map(KnownInstrument::name))
                .or(() -> DemoMode.active() ? DemoCompanies.byIsin(isin).map(company -> company.instrument().name()) : Optional.empty())
                .map(CompanyNames::shortName).filter(name -> !name.isBlank());
    }

    void open(Value value) {
        withInstrument(value, onOpen);
    }

    /** The common right-click menu of a security. */
    void menu(Value value, Node owner, double x, double y) {
        withInstrument(value, instrument -> InstrumentActions.show(services, new InstrumentActions.Target(instrument, null, null, PanelKind.NEWS, owner), x, y));
    }

    private void withInstrument(Value value, Consumer<Instrument> then) {
        worker.execute(() -> {
            Instrument found = instrument(value);
            Platform.runLater(() -> then.accept(found));
        });
    }

    private Instrument instrument(Value value) {
        String id = DemoMode.active() ? DemoCompanies.byIsin(value.isin()).map(company -> company.instrument().id()).orElse(value.isin()) : value.isin();
        try {
            Optional<Instrument> known = overview == null ? Optional.empty() : overview.instrument(id);
            if (known.isPresent()) return known.get();
        } catch (RuntimeException unreachable) {
            // Without the broker its name and number are enough for most entries.
        }
        return new Instrument(id, value.name(), "", "", value.isin(), "", BigDecimal.ONE, List.of(), "", "Aktie");
    }
}
