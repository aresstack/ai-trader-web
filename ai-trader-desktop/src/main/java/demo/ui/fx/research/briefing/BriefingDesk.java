package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.BackgroundTask;
import com.aresstack.aitrader.application.briefing.Assessment;
import com.aresstack.aitrader.application.briefing.BriefingLayout;
import com.aresstack.aitrader.application.briefing.BriefingSources;
import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.aresstack.aitrader.application.briefing.StockBriefings;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductLink;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * What all pages of securities share: the loader with its sources, the notes, how the user arranged his cards and
 * what the advisors wrote. One for the whole program, so two windows with the same stock ask only once.
 */
final class BriefingDesk {
    /** How often the loader looks whether something on an open page has grown old. */
    private static final int TICK_SECONDS = 20;

    private final DesktopContext context;
    private final Clock clock;
    private final BriefingFiles files;
    private final CompanyDirectory directory;
    private final SecurityNotes notes;
    private final BriefingSources sources;
    private final StockBriefings briefings;
    private final AtomicReference<MarketMap> map = new AtomicReference<>();
    private final ReadOnlyObjectWrapper<BriefingFiles.View> view;
    private final Map<String, Assessment> written = new ConcurrentHashMap<>();
    private final ReadOnlyObjectWrapper<String> writtenFor = new ReadOnlyObjectWrapper<>();

    BriefingDesk(DesktopContext context, Clock clock, BriefingFiles files, CompanyDirectory directory, SecurityNotes notes) {
        this.context = context;
        this.clock = clock;
        this.files = files;
        this.directory = directory;
        this.notes = notes;
        view = new ReadOnlyObjectWrapper<>(files.view());
        written.putAll(files.assessments());
        sources = new BriefingSources(clock, context.overview(), context.news(), context.securityInfo(), this::map, directory, LeadIndexes.bundled(),
                context.research(), files.headlines(), new ProductReader(context)::read);
        briefings = new StockBriefings(clock, this::map);
        sources.connect(briefings);
        if (context.indices() != null) context.indices().observe(event -> map.set(null));
        // What could not be read without the broker is asked for as soon as he answers.
        context.connection().stateProperty().addListener((property, before, state) -> {
            if (state == ConnectionController.State.CONNECTED) context.worker().execute(briefings::retry);
        });
    }

    /** Looks after the open pages from now on. */
    void start() {
        ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor(run -> {
            Thread thread = new Thread(run, "stock-briefing-clock");
            thread.setDaemon(true);
            return thread;
        });
        ticker.scheduleWithFixedDelay(briefings::tick, TICK_SECONDS, TICK_SECONDS, TimeUnit.SECONDS);
    }

    /** The collected index members; made again only after the collection has changed. */
    private MarketMap map() {
        MarketMap known = map.get();
        if (known != null || context.indices() == null) return known;
        known = MarketMap.of(context.indices().catalog(), context.indices()::composition);
        map.compareAndSet(null, known);
        return known;
    }

    DesktopContext context() {
        return context;
    }

    Clock clock() {
        return clock;
    }

    StockBriefings briefings() {
        return briefings;
    }

    SecurityNotes notes() {
        return notes;
    }

    CompanyDirectory directory() {
        return directory;
    }

    /** What a page about this security is about; a product's underlying is named as soon as it is known. Reads files at first. */
    Subject subject(Instrument instrument, Listing listing) {
        ProductLink link = links().focus(instrument);
        Subject subject = Subject.of(instrument, listing, map());
        if (link.product() && subject.form() != SecurityForm.DERIVATIVE) subject = new Subject(instrument, listing, SecurityForm.DERIVATIVE, subject.home(), null);
        return subject.form() == SecurityForm.DERIVATIVE && link.known() ? subject.withCompany(ProductReader.identified(context, link.subject()), map()) : subject;
    }

    /** The one place for exchange rates. */
    CurrencyRates rates() {
        return context.research().findOr(CurrencyRates.class, CurrencyRates.none());
    }

    /** What foreign headlines say in German, as in the news window. */
    NewsInGerman german() {
        return context.research().findOr(NewsInGerman.class, NewsInGerman.none());
    }

    /** The service that knows which security moves a product. */
    ProductLinks links() {
        return context.research().findOr(ProductLinks.class, ProductLinks.none());
    }

    /** What is known about a product and its underlying right now; never waits. */
    ProductLink link(Instrument instrument) {
        return links().find(instrument);
    }

    // ── The user's arrangement ────────────────────────────────

    /** Changes for every open page at once. */
    ReadOnlyObjectProperty<BriefingFiles.View> viewProperty() {
        return view.getReadOnlyProperty();
    }

    BriefingLayout layout() {
        return view.get().layout();
    }

    void arrange(BriefingLayout layout) {
        change(new BriefingFiles.View(layout, view.get().period()));
    }

    void choosePeriod(String period) {
        change(new BriefingFiles.View(view.get().layout(), period));
    }

    private void change(BriefingFiles.View next) {
        if (next.equals(view.get())) return;
        view.set(next);
        files.save(next);
    }

    // ── Strengths and weaknesses ──────────────────────────────

    /** Asks the advisors' model once, because the user wants it now. Blocks; throws with a sentence for the user. */
    String advise(String brief, String question) {
        BackgroundModel model = context.research().find(BackgroundModel.class)
                .orElseThrow(() -> new IllegalStateException("Dafür muss in den Einstellungen unter „Berater“ ein Modell gewählt sein."));
        return model.ask(BackgroundTask.of("Stärken und Schwächen einer Aktie beschreiben", brief, question).wishedByUser()).text();
    }

    /** What an advisor wrote about a security; empty when none did. */
    Optional<Assessment> written(String key) {
        return Optional.ofNullable(written.get(key));
    }

    void write(String key, Assessment assessment) {
        if (assessment == null) written.remove(key);
        else written.put(key, assessment);
        files.saveAssessments(written);
        writtenFor.set(null);
        writtenFor.set(key);
    }

    /** The security an advisor has just written about. */
    ReadOnlyObjectProperty<String> writtenForProperty() {
        return writtenFor.getReadOnlyProperty();
    }
}
