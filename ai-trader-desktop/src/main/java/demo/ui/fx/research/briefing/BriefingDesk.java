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
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductLink;
import demo.ui.fx.BrokerInstruments;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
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
import java.util.function.Consumer;

/**
 * What all pages of securities share: the loader with its sources, the notes, how the user arranged his cards and
 * what the advisors wrote. One for the whole program, so two windows with the same stock ask only once.
 */
public final class BriefingDesk implements AutoCloseable {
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
    private final ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor(run -> {
        Thread thread = new Thread(run, "stock-briefing-clock");
        thread.setDaemon(true);
        return thread;
    });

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
        ticker.scheduleWithFixedDelay(briefings::tick, TICK_SECONDS, TICK_SECONDS, TimeUnit.SECONDS);
    }

    @Override public void close() {
        ticker.shutdownNow();
    }

    /** The collected index members; made again only after the collection has changed. */
    private MarketMap map() {
        MarketMap known = map.get();
        if (known != null || context.indices() == null) return known;
        known = MarketMap.of(context.indices().catalog(), context.indices()::composition);
        map.compareAndSet(null, known);
        return known;
    }

    public DesktopContext context() {
        return context;
    }

    public Clock clock() {
        return clock;
    }

    StockBriefings briefings() {
        return briefings;
    }

    SecurityNotes notes() {
        return notes;
    }

    public CompanyDirectory directory() {
        return directory;
    }

    /** What a page about this security is about; a product's underlying is named as soon as it is known. Reads files at first. */
    Subject subject(Instrument chosen, Listing listing) {
        ProductLink link = links().focus(chosen);
        // A share that a product sheet has named may come without its ISIN, by which everything about it is kept.
        Instrument instrument = link.product() ? chosen : ProductReader.identified(context, chosen);
        Subject subject = Subject.of(instrument, listing, map());
        if (link.product() && subject.form() != SecurityForm.DERIVATIVE) subject = new Subject(instrument, listing, SecurityForm.DERIVATIVE, subject.home(), null);
        return subject.form() == SecurityForm.DERIVATIVE && link.known() ? subject.withCompany(ProductReader.identified(context, link.subject()), map()) : subject;
    }

    /** The one place for exchange rates. */
    public CurrencyRates rates() {
        return context.research().findOr(CurrencyRates.class, CurrencyRates.none());
    }

    /** What foreign headlines say in German, as in the news window. */
    NewsInGerman german() {
        return context.research().findOr(NewsInGerman.class, NewsInGerman.none());
    }

    /** The service that knows which security moves a product. */
    public ProductLinks links() {
        return context.research().findOr(ProductLinks.class, ProductLinks.none());
    }

    /** What is known about a product and its underlying right now; never waits. */
    public ProductLink link(Instrument instrument) {
        return links().find(instrument);
    }

    /**
     * Looks a security up at the broker, e.g. because the user has clicked its name somewhere. When there is none, or no
     * connection, the user is told.
     *
     * @param code  its ISIN or WKN
     * @param name  how it was called where the user clicked; may be empty
     * @param found gets it on the FX thread
     */
    public void find(String code, String name, Consumer<Instrument> found) {
        String wanted = code.strip();
        context.worker().execute(() -> {
            Instrument instrument;
            try {
                instrument = (wanted.length() == 12 ? BrokerInstruments.byIsin(context.overview(), wanted)
                        : SelectionDefaults.instrument(context.overview().findInstruments(wanted).instruments(), wanted)).orElse(null);
            } catch (RuntimeException unavailable) {
                instrument = null;
            }
            Instrument known = instrument;
            Platform.runLater(() -> {
                if (known != null) found.accept(known);
                else notFound(wanted, name);
            });
        });
    }

    private void notFound(String code, String name) {
        boolean offline = Offline.is(context.connection());
        context.research().find(Notifications.class).ifPresent(notifications -> notifications.tell(new Notice("briefing-" + code, Notice.Kind.PROBLEM,
                (name.isBlank() ? code : name) + " lässt sich nicht öffnen", offline ? "Dafür wird die Verbindung zu comdirect gebraucht. Verbinde dich und klicke noch einmal."
                : "comdirect führt dieses Wertpapier nicht.", null, clock.instant(), null)));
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
