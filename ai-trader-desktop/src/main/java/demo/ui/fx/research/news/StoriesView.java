package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.news.reaction.NewsReactions;
import com.aresstack.aitrader.application.news.reaction.PriceReaction;
import com.aresstack.aitrader.application.news.reaction.ReactionText;
import com.aresstack.aitrader.application.news.story.HeadlineReader;
import com.aresstack.aitrader.application.news.story.MarketPart;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsDesk.Board;
import com.aresstack.aitrader.application.news.story.NewsReport;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.NewsViews;
import com.aresstack.aitrader.application.news.story.StoryFilter;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.application.news.story.StoryFilter.Scope;
import com.aresstack.aitrader.application.news.story.StoryPage;
import com.aresstack.aitrader.application.news.story.StoryRegion;
import com.aresstack.aitrader.application.news.story.StoryTexts;
import com.aresstack.aitrader.application.news.story.StoryTimes;
import com.aresstack.aitrader.application.news.story.StoryTopic;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.search.InstrumentDirectory;
import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.application.workspace.PanelSettings.NewsSettings;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.NewsPeriod;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import com.aresstack.aitrader.domain.product.ProductLink;
import demo.ui.fx.DemoMode;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.export.CsvExportDialog;
import demo.ui.fx.export.ExportActions;
import demo.ui.fx.export.PrintPages;
import demo.ui.fx.export.PrintPreview;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.setup.access.AccessHint;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.ui.MultiChoiceMenu;
import demo.ui.fx.ui.OnScreen;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.ToggleIconButton;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.ui.WhenSeen;
import demo.ui.fx.workspace.DesktopContext;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableMap;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.InputEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The news window: one row per story, and the chosen story beside the list, below it or in its place, as the room allows.
 * It shows what the {@link NewsDesk} holds, with or without a login, and what it showed stays until there is something
 * newer to show.
 *
 * <p>The place and the line of business it is narrowed to are shared with the windows linked with it ({@link #narrow}).
 * The news of one security never go by them; of the two the user chose last is on screen ({@link #turn}, {@link #back}).
 */
public final class StoriesView extends BorderPane implements AutoCloseable {
    /** Where the article stands. */
    private enum Place {
        RIGHT, BELOW, INSTEAD
    }

    /** From these sizes on the article has a place beside the list without anybody asking for it. */
    private static final double RIGHT_FROM = 860, BELOW_FROM = 460, BELOW_HIGH = 520;
    /** The smallest window in which the user's own choice of the place still leaves both parts readable. */
    private static final double RIGHT_AT_LEAST = 520, BELOW_AT_LEAST = 300;
    /** Room for the search field below which the filters move to a row of their own. */
    private static final double SEARCH_ROOM = 120;
    private static final Duration OUTDATED = Duration.ofMinutes(30);
    /** Whoever has not touched the program for so long is not looking at it. */
    private static final long PRESENT_NANOS = Duration.ofMinutes(3).toNanos();
    private static final double WIDEST_TIP = 520;
    /** Below this width, that of a window at the edge of the screen, the names in the drop-down are shorter. */
    private static final double NARROW = 420;
    private static final int OLDER_DAYS = 14, VALUES_IN_A_ROW = 2, VALUES_IN_THE_READER = 8, MEASURED = 4, PUBLISHERS = 30;
    private static final System.Logger LOG = System.getLogger(StoriesView.class.getName());

    private final DesktopContext context;
    private final NewsDesk desk;
    private final NewsInGerman german;
    private final NewsWindowMemory memory;
    private final ProductLinks links;
    private final ConnectionController connection;
    private final ArticleTexts texts;
    private final StoryValues values;
    private final MarketParts parts;
    private final NewsReactions reactions;
    /** What is on screen here, for whoever answers questions on the news. */
    private final NewsViews.Place mirror;
    private final RowVoice rowVoice = new RowVoice();
    private final StoryList list;
    private final StoryReader reader;

    /** What the user follows and the way to follow more; null where that is not to be had. */
    private final NewsSubscriptions orders;
    private final FollowActions following;
    private final StoryScopes scopes;
    private final MultiChoiceMenu<String> themes = new MultiChoiceMenu<String>("Nur bestimmte Themen", "Alle Themen").narrowing();
    private final MultiChoiceMenu<StoryRegion> regions = new MultiChoiceMenu<StoryRegion>("Nur bestimmte Regionen", "Alle Regionen").narrowing();
    private final ChoiceMenu<NewsPeriod> periods = new ChoiceMenu<>("Zeitraum");
    private final SearchField search = new SearchField("Suchen", Icons.SEARCH);
    private final IconButton follow = new IconButton(Icons.FEED, "Thema verfolgen");
    private final ToggleIconButton more = new ToggleIconButton(Icons.FILTER, "Themen, Regionen und Zeitraum");
    private final FitRow row = new FitRow(Ui.GAP);
    private final FlowPane second = new FlowPane(Ui.GAP, 4);
    private final VBox filters = new VBox(row, second);
    private final SplitPane split = new SplitPane();
    private final EmptyState empty = new EmptyState(Icons.NEWS, "").loading("Nachrichten werden geladen");
    private final Label status = new Label();
    private final IconButton toList = new IconButton(Icons.LIST, "Zurück zur Liste", "Esc");
    private final IconButton previous = new IconButton(Icons.ARROW_LEFT, "Vorige Meldung", "←");
    private final IconButton next = new IconButton(Icons.ARROW_RIGHT, "Nächste Meldung", "→");
    private final IconButton ask = new IconButton(Icons.CHAT, "Berater fragen");
    private final IconButton topic = new IconButton(Icons.FEED, "Dieses Thema verfolgen");
    private final IconButton thesis = new IconButton(Icons.BULB, "These aus dieser Meldung erstellen");
    private final IconButton shut = new IconButton(Icons.CLOSE, "Artikel schließen", "Esc");

    /** What the text in the search field finds in the days before those the desk holds. */
    private final OlderHits older;
    private final FollowInput.Answer answer = new Ordered();
    private final PauseTransition typed = new PauseTransition(javafx.util.Duration.millis(250));
    /** Prices come one after the other; they are written a few at a time. */
    private final PauseTransition priced = new PauseTransition(javafx.util.Duration.millis(300));
    private final Timeline clock = new Timeline(new KeyFrame(javafx.util.Duration.seconds(20), event -> tick()));
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofVirtual().name("news-page").factory());
    private final List<Subscription> subscriptions = new ArrayList<>();
    private final ChangeListener<ConnectionController.State> session = (observable, before, now) -> sessionChanged(now);
    private final EventHandler<InputEvent> touch = event -> touched = System.nanoTime();
    private Subscription watching;

    private Consumer<NewsSettings> onSettings = settings -> { };
    private Consumer<NewsStory> onAsk = story -> { };
    private Consumer<NewsStory> onThesis = story -> { };
    private Runnable onSources;
    private Consumer<MarketScope> onMarket = chosen -> { };
    private Supplier<Optional<Instrument>> chosen = Optional::empty;

    private NewsSettings settings = new NewsSettings(Scope.THIS);
    private MarketScope market = MarketScope.ALL;
    /** What of it means nothing for the news on screen, see {@link #gaps()}. */
    private final ObservableMap<MarketScope.Part, String> gaps = FXCollections.observableMap(new EnumMap<>(MarketScope.Part.class));
    /** See {@link #aboutSecurity()}. */
    private final ReadOnlyBooleanWrapper aboutSecurity = new ReadOnlyBooleanWrapper(true);
    private Instrument instrument;
    private Board board;
    private Focus focus = Focus.none();
    /** What the page on screen was narrowed by. */
    private StoryFilter filter = StoryFilter.of(Scope.IMPORTANT);
    private StoryPage page = new StoryPage(List.of());
    /** The stories whose rows the user sees. */
    private List<NewsStory> seen = List.of();
    private Place place = Place.INSTEAD;
    /** The user has a story open; without room beside the list it stands in its place. */
    private boolean open;
    /** A story was opened since the user asked for the list that is on screen or on its way: it stays, whether the list has it or not. */
    private boolean kept;
    private final WhenSeen composing = new WhenSeen(this, this::compose);
    private boolean busy, again, afresh, closed;
    private String wanted = "";
    private String panel = "";
    private String message = "";
    private Instant messageAt = Instant.MIN;
    private Instant shownSince;
    private LocalDate shownDay;
    private volatile long touched = System.nanoTime();

    public StoriesView(DesktopContext context, NewsDesk desk) {
        this.context = context;
        this.desk = desk;
        this.board = desk.board();
        german = context.research().findOr(NewsInGerman.class, NewsInGerman.none());
        memory = context.research().findOr(NewsWindowMemory.class, NewsWindowMemory.none());
        links = context.research().findOr(ProductLinks.class, ProductLinks.none());
        orders = context.research().findOr(NewsSubscriptions.class, null);
        following = orders == null ? null : context.research().findOr(FollowActions.class, null);
        scopes = new StoryScopes(following == null ? null : orders, desk.clock(), desk.zone(), StoryScopes.Choice.of(settings));
        connection = context.connection();
        older = new OlderHits(desk, () -> compute(false));
        texts = new ArticleTexts(context.research().find(StoryTexts.class).orElseGet(() -> PublisherPages.texts(context)));
        mirror = context.research().findOr(NewsViews.class, new NewsViews()).open();
        values = new StoryValues(desk.companies(), InstrumentDirectory.bundled(), context.overview(), context.research(), context.worker());
        parts = new MarketParts(context.indices(), context.research().findOr(StockSectors.class, new StockSectors()), () -> Platform.runLater(() -> compute(false)));
        reactions = context.research().findOr(NewsReactions.class, NewsReactions.none());
        list = new StoryList(rowVoice, stories -> {
            seen = stories;
            german.wish(stories.stream().map(story -> story.lead().title()).toList());
            changed();
        });
        reader = new StoryReader(new ReaderVoice(), texts, german, memory.state().textSize());
        getStyleClass().add("stories");
        setId("news");
        buildFilters();
        buildActions();
        list.setPlaceholder(empty);
        list.setContextMenu(menu());
        list.setOnChosen(story -> {
            if (reading()) read(story);
            else changed();
        });
        list.setOnOpen(this::open);
        list.setOnEnd(this::reachFurther);
        split.getStyleClass().add("story-split");
        split.setMinSize(0, 0);
        split.getItems().setAll(List.of(list));
        split.addEventHandler(MouseEvent.MOUSE_RELEASED, this::rememberDivider);
        status.getStyleClass().add("panel-status");
        status.setId("news-status");
        status.setMaxWidth(Double.MAX_VALUE);
        status.setMinWidth(0);
        setTop(filters);
        setCenter(split);
        setBottom(new VBox(AccessHint.of("comdirect", "Die Schlagzeilen von comdirect kommen nach der Anmeldung dazu.").then(desk::read), status));
        setMinSize(0, 0);
        addEventFilter(KeyEvent.KEY_PRESSED, this::key);
        EventHandler<InputEvent> use = event -> mirror.used();
        addEventFilter(MouseEvent.MOUSE_PRESSED, use);
        addEventFilter(ScrollEvent.SCROLL, use);
        addEventFilter(KeyEvent.KEY_PRESSED, use);

        widthProperty().addListener(observable -> Platform.runLater(this::arrange));
        heightProperty().addListener(observable -> Platform.runLater(this::arrange));
        sceneProperty().addListener((observable, before, now) -> {
            if (before != null) before.removeEventFilter(InputEvent.ANY, touch);
            if (now != null) now.addEventFilter(InputEvent.ANY, touch);
            Platform.runLater(this::tick);
        });
        subscriptions.add(OnScreen.follow(this, seen -> Platform.runLater(this::tick)));
        typed.setOnFinished(event -> compute(true));
        priced.setOnFinished(event -> {
            list.update();
            reader.write();
        });
        clock.setCycleCount(Animation.INDEFINITE);
        clock.play();
        subscriptions.add(desk.onChange(() -> Platform.runLater(() -> compute(false))));
        subscriptions.add(german.onChange(() -> Platform.runLater(this::translated)));
        subscriptions.add(reactions.onChange(() -> Platform.runLater(() -> {
            if (!closed && priced.getStatus() != Animation.Status.RUNNING) priced.playFromStart();
        })));
        subscriptions.add(memory.onChange(() -> {
            reader.resize(memory.state().textSize());
            arrange();
        }));
        subscriptions.add(links.onChange(link -> Platform.runLater(() -> {
            if (instrument != null && link.instrument().id().equals(instrument.id())) compute(!kept);
        })));
        if (following != null) {
            Runnable changed = () -> Platform.runLater(this::topicsChanged);
            orders.onChange(changed);
            subscriptions.add(() -> orders.removeListener(changed));
        }
        if (connection != null) connection.stateProperty().addListener(session);
        compute(true);
    }

    /** What is said about a story, in the language the user reads. */
    private abstract class Voice implements StoryRow.Voice {
        @Override public String title(NewsStory story) {
            return shown(story);
        }

        @Override public String original(NewsStory story) {
            return StoriesView.this.original(story);
        }

        @Override public boolean isNew(NewsStory story) {
            return desk.look().isNew(story);
        }

        @Override public Optional<PriceReaction> reaction(NewsStory story, StoryValues.Value value) {
            return reactions.answer(NewsReactions.Question.of(story, value.isin()));
        }

        @Override public void open(StoryValues.Value value) {
            values.open(value);
        }

        @Override public void menu(StoryValues.Value value, Region owner, double x, double y) {
            values.menu(value, owner, x, y);
        }

        @Override public Instant now() {
            return desk.clock().instant();
        }

        @Override public java.time.ZoneId zone() {
            return desk.zone();
        }
    }

    private final class RowVoice extends Voice {
        /** In the news of one security its own price comes first and needs no name; a market is named once it has answered. */
        @Override public List<StoryValues.Value> values(NewsStory story) {
            List<StoryValues.Value> shown = new ArrayList<>(values.of(story, VALUES_IN_A_ROW + 1));
            if (scopes.scope() == Scope.THIS) ownIn(story).ifPresent(own -> {
                shown.removeIf(value -> value.isin().equals(own.isin()));
                shown.addFirst(own);
            });
            if (shown.isEmpty()) market(story).filter(market -> reaction(story, market).filter(PriceReaction::traded).isPresent()).ifPresent(shown::add);
            return shown.subList(0, Math.min(VALUES_IN_A_ROW, shown.size()));
        }

        /** The market has something to say only about what matters; beside every small report its price would tell nothing. */
        private Optional<StoryValues.Value> market(NewsStory story) {
            return story.important() ? values.market(story) : Optional.empty();
        }

        /** The securities whose prices this row shows or waits for. */
        private List<StoryValues.Value> measured(NewsStory story) {
            List<StoryValues.Value> shown = values(story);
            return shown.isEmpty() ? market(story).stream().toList() : shown;
        }

        @Override public boolean own(StoryValues.Value value) {
            return scopes.scope() == Scope.THIS && subject().filter(value::equals).isPresent();
        }
    }

    private final class ReaderVoice extends Voice implements StoryReader.Voice {
        /** The warrant in the window, what it follows, and the companies the story is about itself. */
        @Override public List<ReactionTable.Entry> measured(NewsStory story) {
            List<ReactionTable.Entry> entries = new ArrayList<>();
            product(story).ifPresent(product -> entries.add(new ReactionTable.Entry("Dieser Schein", product.name(), null,
                    reactions.answer(NewsReactions.Question.of(story, product.id())).orElse(null))));
            String why = story.companies().isEmpty() && ownIn(story).isEmpty() ? "\nDie Meldung nennt kein Unternehmen. Hier steht, was der Markt daraus gemacht hat." : "";
            for (StoryValues.Value value : told(story)) {
                entries.add(new ReactionTable.Entry(value.name(), "Zeigt " + value.name() + " in den verbundenen Fenstern" + why, value,
                        reaction(story, value).orElse(null)));
            }
            return entries;
        }

        @Override public boolean awaited(NewsStory story) {
            return questions(story).stream().anyMatch(reactions::pending);
        }

        @Override public List<StoryValues.Value> values(NewsStory story) {
            List<StoryValues.Value> told = told(story);
            return values.of(story, VALUES_IN_THE_READER).stream().filter(value -> !told.contains(value)).toList();
        }

        @Override public boolean own(StoryValues.Value value) {
            return false;
        }
    }

    /** The security the news of this window are about, by its everyday name; for a warrant the share or index behind it. */
    private Optional<StoryValues.Value> subject() {
        String id = focus.isin().isEmpty() ? focus.instrumentId() : focus.isin();
        return id.isEmpty() ? Optional.empty() : Optional.of(new StoryValues.Value(id, values.name(id).orElse(focus.label())));
    }

    private Optional<StoryValues.Value> ownIn(NewsStory story) {
        return subject().filter(own -> focus.holds(story));
    }

    /** The warrant or certificate the user chose, for a story about what it follows. */
    private Optional<Instrument> product(NewsStory story) {
        if (instrument == null || !focus.holds(story)) return Optional.empty();
        return Stream.of(chosen.get(), Optional.of(instrument)).flatMap(Optional::stream).filter(this::follows).findFirst();
    }

    private boolean follows(Instrument product) {
        ProductLink link = links.find(product);
        return link.product() && (product.id().equals(instrument.id()) || link.underlying().filter(behind -> behind.id().equals(instrument.id())).isPresent());
    }

    /** The securities whose prices tell most about a story: that of the window, then the companies it is about itself; without any the market. */
    private List<StoryValues.Value> told(NewsStory story) {
        Set<StoryValues.Value> told = new LinkedHashSet<>();
        ownIn(story).ifPresent(told::add);
        values.of(story, VALUES_IN_THE_READER).stream().filter(value -> story.about("", value.isin())).forEach(told::add);
        if (told.isEmpty()) values.market(story).ifPresent(told::add);
        return told.stream().limit(MEASURED).toList();
    }

    private Set<NewsReactions.Question> questions(NewsStory story) {
        Set<NewsReactions.Question> questions = new LinkedHashSet<>();
        product(story).ifPresent(product -> questions.add(NewsReactions.Question.of(story, product.id())));
        told(story).forEach(value -> questions.add(NewsReactions.Question.of(story, value.isin())));
        return questions;
    }

    /** Something else is on screen: the prices behind it are read, and whoever answers questions on the news learns of it. */
    private void changed() {
        askForPrices();
        if (closed) return;
        boolean security = filter.scope() == Scope.THIS && focus.set();
        boolean instead = place == Place.INSTEAD && reading();
        mirror.show(new NewsViews.View(panel, filter, security, focus, scopes.one().map(NewsSubscription::label).stream().toList(), page, instead ? List.of() : seen,
                reading() ? reader.story().orElse(null) : null, instead, list.chosen().orElse(null), onScreen()));
    }

    /** Has the prices behind what is on screen read: the open story first, then the rows from the top. */
    private void askForPrices() {
        Set<NewsReactions.Question> questions = new LinkedHashSet<>();
        if (!closed && onScreen()) {
            if (reading()) reader.story().map(this::questions).ifPresent(questions::addAll);
            if (place != Place.INSTEAD || !reading()) {
                for (NewsStory story : seen) rowVoice.measured(story).forEach(value -> questions.add(NewsReactions.Question.of(story, value.isin())));
            }
        }
        reactions.show(this, List.copyOf(questions));
    }

    // --- What the window around it says and hears ------------------------------------------------

    /** The id of the window these news are in, as the tools of the advisors call it. */
    public void setPanel(String id) {
        panel = id;
        changed();
    }

    /** The security the window is about; null for none. */
    public void show(Instrument shown) {
        if (instrument != null && shown != null && instrument.id().equals(shown.id())) {
            // Perhaps by another warrant on the same share.
            reader.write();
            changed();
            return;
        }
        instrument = shown;
        if (shown != null) {
            links.focus(shown);
            context.worker().execute(() -> desk.about(links.subject(shown)));
        }
        compute(true);
    }

    /** Where the window gets to show the share behind a warrant, this tells the warrant itself: its price counts as well. */
    public void setChosen(Supplier<Optional<Instrument>> source) {
        chosen = source;
    }

    /** Shows the news the given settings ask for, without telling {@link #setOnSettings}. */
    public void set(NewsSettings wanted) {
        if (wanted.equals(settings)) return;
        StoryScopes.Choice shown = scopes.show(StoryScopes.Choice.of(wanted));
        settings = wanted.with(shown.scope(), shown.followed());
        tellCategories();
        themes.setChosen(wanted.themes());
        periods.setWanted(wanted.period());
        // Until there is a page, nothing on screen speaks against the title.
        if (page.sections().isEmpty()) tellSubject();
        compute(true);
    }

    /** The place and the line of business this window and those linked with it are narrowed to, wherever they were chosen. */
    public void narrow(MarketScope shared) {
        if (shared.equals(market)) return;
        market = shared;
        // Without them the news of the security are what is left to show.
        if (market.everything()) scopes.turn(false);
        tellPlace();
        compute(true);
    }

    /** The user chose what the window is narrowed to just now: the news of a security make room for what matters there. */
    public void turn() {
        if (!scopes.turn(!market.everything())) return;
        tellPlace();
        compute(true);
    }

    /** The user turned to a security: a window that shows the news of its security shows them again. */
    public void back() {
        if (!scopes.turn(false)) return;
        tellPlace();
        compute(true);
    }

    /** Whether the news on screen are those of the window's security, or would be if it had one, as a window's title wants to know it. */
    public ObservableValue<Boolean> aboutSecurity() {
        return aboutSecurity.getReadOnlyProperty();
    }

    /** What of the shared place and line of business means nothing for the news on screen, as a window's title wants to know it. */
    public ObservableMap<MarketScope.Part, String> gaps() {
        return gaps;
    }

    /** Called with the place and line of business the user chose here, for the windows linked with this one. */
    public void setOnMarket(Consumer<MarketScope> handler) {
        onMarket = handler;
    }

    /** Called whenever the user chooses other news. */
    public void setOnSettings(Consumer<NewsSettings> handler) {
        onSettings = handler;
    }

    /** Called with the security the user clicked in a story. */
    public void setOnSecurity(Consumer<Instrument> handler) {
        values.setOnOpen(handler);
    }

    /** Called with the story the user wants to ask an advisor about. */
    public void setOnAsk(Consumer<NewsStory> handler) {
        onAsk = handler;
    }

    /** Called with the story the user wants to make a thesis of. */
    public void setOnThesis(Consumer<NewsStory> handler) {
        onThesis = handler;
        thesis.setVisible(true);
        thesis.setManaged(true);
    }

    /** Opens the window that says which source delivers and what helps with one that does not. */
    public void setOnSources(Runnable handler) {
        onSources = handler;
    }

    /** The story the user has chosen, or the one that is open. */
    public Optional<NewsStory> chosen() {
        return reading() && reader.story().isPresent() ? reader.story() : list.chosen();
    }

    /** The headline of a story as it is on screen. */
    public String shown(NewsStory story) {
        return invented(german.headline(story.lead().title()).map(HeadlineReader::plain).filter(title -> !title.isBlank()).orElse(story.title()));
    }

    /** The headline of a story as it was written; empty when it is on screen that way. */
    public String original(NewsStory story) {
        String original = invented(story.title());
        return original.equals(shown(story)) ? "" : original;
    }

    /** A headline of the demo says that it is made up, unless its invented names say so: on a picture it would look real. */
    private static String invented(String title) {
        return DemoMode.active() && !title.contains("Demo") ? "Demo: " + title : title;
    }

    /** Opens the story with this report, also when the list does not show it; one that is not there yet as soon as it is. */
    public void open(String reportId) {
        wanted = reportId == null ? "" : reportId;
        openWanted();
    }

    /** Reads every source again, and the topics on screen before it is their turn. */
    public void refresh() {
        desk.read();
        scopes.read(() -> Platform.runLater(this::tellState));
        tellState();
    }

    // --- Building --------------------------------------------------------------------------------

    private void buildFilters() {
        scopes.setOnChosen(chosen -> choose(settings.with(chosen.scope(), chosen.followed())), () -> {
            Bounds list = scopes.menu().localToScreen(scopes.menu().getBoundsInLocal());
            following.open(scopes.menu(), list.getMinX(), list.getMaxY(), "", answer);
        }, this::cancel);
        themes.setId("news-themes");
        desk.themes().company().forEach(theme -> themes.add(theme, theme));
        themes.divide();
        desk.themes().world().forEach(theme -> themes.add(theme, theme));
        themes.setOnChosen(chosen -> choose(settings.withThemes(chosen)));
        AdvisorMay.choose(themes, themes::choices);
        regions.setId("news-regions");
        for (StoryRegion region : StoryRegion.values()) regions.add(region, region.label());
        regions.setOnChosen(chosen -> choose(market.withPlace(StoryRegion.place(chosen).orElse(null))));
        AdvisorMay.choose(regions, regions::choices);
        periods.setId("news-period");
        for (NewsPeriod period : NewsPeriod.values()) periods.add(period, period == NewsPeriod.ALL ? "Alle Tage" : period.label());
        periods.setWanted(settings.period());
        periods.setOnChosen(period -> choose(settings.with(period)));
        search.setId("news-search");
        search.textField().setTooltip(new Tooltip("Sucht in allen gespeicherten Nachrichten, bis zu drei Monate zurück.\nIn Anführungszeichen zählt der genaue Wortlaut."));
        search.textProperty().addListener(observable -> typed.playFromStart());
        HBox.setHgrow(search, Priority.ALWAYS);
        follow.setId("news-follow");
        follow.setOnAction(event -> follow());
        follow.setVisible(following != null);
        follow.managedProperty().bind(follow.visibleProperty());
        more.setId("news-filter");
        more.selectedProperty().addListener(observable -> arrangeFilters());
        row.getStyleClass().add("toolbar");
        row.shrinks(search);
        row.getChildren().setAll(scopes.menu(), search, follow, more);
        second.getStyleClass().add("story-filters");
        second.getChildren().setAll(themes, regions, periods);
        second.setManaged(false);
        second.setVisible(false);
    }

    private void buildActions() {
        toList.setId("news-back");
        toList.setOnAction(event -> close(true));
        previous.setId("news-previous");
        previous.setOnAction(event -> list.step(-1));
        next.setId("news-next");
        next.setOnAction(event -> list.step(1));
        ask.setId("news-ask");
        ask.setOnAction(event -> reader.story().ifPresent(story -> onAsk.accept(story)));
        topic.setId("news-topic");
        topic.setOnAction(event -> reader.story().ifPresent(story -> following.openUnder(topic, topicOf(story), answer)));
        topic.setVisible(following != null);
        topic.managedProperty().bind(topic.visibleProperty());
        thesis.setId("news-thesis");
        thesis.setOnAction(event -> reader.story().ifPresent(story -> onThesis.accept(story)));
        thesis.setVisible(false);
        thesis.setManaged(false);
        shut.setId("news-close");
        shut.setOnAction(event -> close(true));
        // Paging and closing only change what is looked at.
        for (IconButton button : List.of(toList, previous, next, shut)) AdvisorMay.press(button);
        reader.setOnSize(size -> memory.change(state -> state.textSize(size)));
        reader.setActions(List.of(), List.of(ask, topic, thesis, shut));
    }

    private ContextMenu menu() {
        MenuItem read = new MenuItem("Lesen");
        read.setOnAction(event -> list.chosen().ifPresent(this::open));
        MenuItem advisor = new MenuItem("Berater fragen");
        advisor.setId("news-ask-advisor");
        advisor.setOnAction(event -> list.chosen().ifPresent(story -> onAsk.accept(story)));
        MenuItem idea = new MenuItem("These erstellen");
        idea.setOnAction(event -> list.chosen().ifPresent(story -> onThesis.accept(story)));
        MenuItem matter = new MenuItem("Thema verfolgen …");
        matter.setOnAction(event -> list.chosen().ifPresent(story -> {
            Point2D at = FollowActions.place(matter, list);
            following.open(list, at.getX(), at.getY(), topicOf(story), answer);
        }));
        matter.setVisible(following != null);
        MenuItem page = new MenuItem("Im Browser öffnen");
        page.setOnAction(event -> list.chosen().map(StoriesView::address).filter(url -> !url.isEmpty()).ifPresent(MarketIntelUi::browse));
        MenuItem copy = new MenuItem("Kopieren");
        copy.setOnAction(event -> list.chosen().ifPresent(this::copy));
        ContextMenu menu = new ContextMenu(advisor, idea, matter, new SeparatorMenuItem(), read, page, copy);
        menu.setOnShowing(event -> {
            Optional<NewsStory> chosen = list.chosen();
            for (MenuItem item : List.of(read, advisor, matter, copy)) item.setDisable(chosen.isEmpty());
            idea.setDisable(chosen.isEmpty() || !thesis.isManaged());
            page.setDisable(chosen.map(StoriesView::address).orElse("").isEmpty());
        });
        return menu;
    }

    private static String address(NewsStory story) {
        return story.page().map(NewsReport.Place::url).orElse("");
    }

    private void copy(NewsStory story) {
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        String address = address(story);
        content.putString(shown(story) + (address.isEmpty() ? "" : "\n" + address));
        Clipboard.getSystemClipboard().setContent(content);
    }

    // --- What is shown ---------------------------------------------------------------------------

    private void choose(NewsSettings chosen) {
        settings = chosen;
        onSettings.accept(chosen);
        compute(true);
    }

    private void choose(MarketScope chosen) {
        narrow(chosen);
        turn();
        onMarket.accept(chosen);
    }

    /** What the window showed keeps standing until the new page is ready; asked again meanwhile, only the last wish counts. */
    private void compute(boolean another) {
        if (closed) return;
        afresh |= another;
        if (another) kept = false;
        if (busy) again = true;
        else composing.run();
    }

    /** Only for somebody who sees it: the news of a hundred sources arrive one after another. */
    private void compose() {
        if (closed || busy) return;
        busy = true;
        again = false;
        boolean anew = afresh;
        afresh = false;
        StoryFilter unplaced = new StoryFilter(scopes.asked().scope(), settings.themes(), MarketPart.WHOLE, settings.sources(), settings.period(), search.getText());
        MarketScope shared = market;
        Instrument about = instrument;
        Set<String> followed = scopes.origins();
        boolean topic = scopes.one().isPresent();
        older.look(search.getText(), firstDay().orElse(null));
        List<NewsStory> hits = older.stories();
        worker.execute(() -> {
            Board now = desk.board();
            Focus on = focus;
            StoryPage next = page;
            StoryFilter asked = unplaced;
            Map<String, Integer> fresh = Map.of();
            try {
                asked = unplaced.with(parts.of(shared));
                on = NewsFocus.of(about, links, context.overview(), now.own()).following(followed);
                // Of the days further back the desk only has what somebody asked for; a list of everything would have gaps there.
                boolean whole = topic || asked.scope() == Scope.THIS && on.set();
                List<NewsStory> stories = !asked.text().isEmpty() ? now.and(hits) : whole ? now.stories() : now.recent(desk.zone());
                next = StoryPage.of(stories, asked, on, desk.look(), desk.text(), desk.clock().instant(), desk.zone());
                fresh = StoryScopes.fresh(now.stories(), desk.look());
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Nachrichten nicht zusammengestellt", failure);
            }
            Focus known = on;
            StoryPage ready = next;
            StoryFilter narrowed = asked;
            Map<String, Integer> counted = fresh;
            Platform.runLater(() -> arrived(now, known, ready, narrowed, counted, anew));
        });
    }

    private void arrived(Board now, Focus on, StoryPage ready, StoryFilter narrowed, Map<String, Integer> fresh, boolean anew) {
        busy = false;
        if (closed) return;
        board = now;
        focus = on;
        filter = narrowed;
        page = ready;
        shownSince = desk.look().since().orElse(null);
        shownDay = today();
        scopes.available(focus.set());
        scopes.fresh(fresh);
        tellPlace();
        tellGaps(narrowed.market());
        tellSubject();
        reachBack();
        tellCategories();
        nothing();
        // What stood there before is not on screen any more; the list tells what is as soon as it rests.
        if (list.show(page)) seen = List.of();
        Optional<NewsStory> reading = reader.story();
        boolean listed = reading.flatMap(list::indexOf).isPresent();
        if (reading.isPresent() && (listed || !anew || kept)) {
            NewsStory newest = board.story(reading.get().id()).orElse(reading.get());
            if (!newest.equals(reading.get())) reader.show(newest);
            list.mark(newest);
        } else {
            beginAgain();
        }
        arrange();
        tellState();
        openWanted();
        if (again || afresh) compute(false);
    }

    /** Another list than before: the article beside it is the first one of the list, not one of the list before. */
    private void beginAgain() {
        open = open && place != Place.INSTEAD;
        Optional<NewsStory> first = page.stories().stream().findFirst();
        reader.show(reading() ? first.orElse(null) : null);
        list.mark(reading() ? first.orElse(null) : null);
    }

    /** Why the list is empty, and the way out. */
    private void nothing() {
        empty.action(null, null).reason(null);
        String asked = search.getText().strip();
        boolean filtered = !settings.themes().isEmpty() || !settings.sources().isEmpty() || settings.period() != NewsPeriod.ALL;
        if (board.stories().isEmpty() && board.loading()) {
            empty.loading("Nachrichten werden geladen");
        } else if (!asked.isEmpty()) {
            if (older.running()) empty.loading("Wird gesucht");
            else if (filtered) empty.show(Icons.FILTER, "Zu „" + asked + "“ passt mit diesen Filtern keine Meldung.").action("Filter löschen", this::clearFilters);
            else empty.show(Icons.SEARCH, "Zu „" + asked + "“ gibt es keine Meldung.").reason(searched());
            // The sources of the program say nothing about it; a news search may.
            if (!older.running() && !filtered && following != null) empty.action("Thema verfolgen", this::follow);
        } else if (scopes.scope() == Scope.FOLLOWED && !filtered && (!narrowed() || scopes.followed().isEmpty())) {
            noTopic();
        } else if (board.stories().isEmpty()) {
            empty.show(Icons.NEWS, "Gerade kommt von keiner Quelle eine Nachricht.").reason(sources()).action("Erneut laden", desk::read);
        } else if (filtered) {
            empty.show(Icons.FILTER, "Keine Meldung passt zu deiner Auswahl.").action("Alles zeigen", this::clearFilters);
        } else if (narrowed() && (scopes.scope() == Scope.MINE || scopes.scope() == Scope.FOLLOWED)) {
            empty.show(Icons.FILTER, "Zu „" + market.name() + "“ gibt es hier gerade keine Meldung.").action("Filter löschen", this::clearFilters);
        } else if (narrowed()) {
            empty.show(Icons.NEWS, "Zu „" + market.name() + "“ gibt es gerade keine Meldung.");
            if (following != null) empty.action("Thema verfolgen", this::follow);
        } else if (settings.scope() == Scope.MINE) {
            empty.show(Icons.NEWS, board.own().isEmpty() ? "In deinem Depot und auf deinen Watchlists steht noch keine Aktie."
                    : "Zu deinen Werten gibt es gerade keine Meldung.").action("Wichtiges zeigen", () -> choose(Scope.IMPORTANT));
        } else {
            empty.show(Icons.NEWS, "Gerade gibt es nichts Wichtiges.").action("Alles zeigen", () -> choose(Scope.ALL));
        }
    }

    /** How far back the search went; empty while nobody searches. */
    private String searched() {
        if (search.getText().isBlank()) return "";
        Instant now = desk.clock().instant();
        LocalDate first = older.first().or(() -> board.recent(desk.zone()).stream().map(NewsStory::time).min(Instant::compareTo).map(time -> time.atZone(desk.zone()).toLocalDate()))
                .orElse(today());
        return "Durchsucht sind alle gespeicherten Nachrichten seit " + StoryTimes.day(firstDay().filter(first::isBefore).orElse(first), today())
                .replace("Heute", "heute").replace("Gestern", "gestern") + ".";
    }

    /** Why there is nothing about the topics the user follows. */
    private void noTopic() {
        List<NewsSubscription> followed = scopes.followed();
        Optional<StoryScopes.Standing> standing = scopes.standing();
        if (followed.isEmpty()) {
            empty.show(Icons.FEED, "Du verfolgst noch kein Thema.").action("Thema verfolgen", this::follow);
        } else if (scopes.reading() || !board.followed().containsAll(scopes.origins())) {
            empty.loading("Wird gelesen");
        } else if (standing.isPresent() && !standing.get().trouble().isEmpty()) {
            empty.show(Icons.FEED, standing.get().trouble() + ".").reason(standing.get().details()).action("Erneut lesen", this::refresh);
        } else {
            empty.show(Icons.FEED, followed.size() == 1 ? "Zu diesem Thema gibt es gerade keine Meldung." : "Zu deinen Themen gibt es gerade keine Meldung.")
                    .reason(standing.map(StoryScopes.Standing::details).orElse(null));
        }
    }

    private void choose(Scope scope) {
        scopes.show(new StoryScopes.Choice(scope, ""));
        choose(settings.with(scope, ""));
    }

    /** Takes the filters away; what stands in the search field stays. */
    private void clearFilters() {
        showAll(StoryScopes.Choice.of(settings));
    }

    /** Shows what the user asked for with nothing else to narrow it, not even the text in the search field. */
    private void show(StoryScopes.Choice wanted) {
        search.setText("");
        typed.stop();
        showAll(wanted);
    }

    private void showAll(StoryScopes.Choice wanted) {
        themes.setChosen(Set.of());
        periods.setWanted(NewsPeriod.ALL);
        scopes.show(wanted);
        if (narrowed()) choose(MarketScope.ALL);
        choose(new NewsSettings(wanted.scope()).with(wanted.scope(), wanted.followed()));
    }

    /** Whether a place or a line of business leaves something out right now. */
    private boolean narrowed() {
        return !market.everything() && scopes.scope() != Scope.THIS;
    }

    /** The drop-down names the place as far as the news on screen go by it, also one that is no entry of it. */
    private void tellPlace() {
        MarketScope.Place at = narrowed() ? market.place() : null;
        Set<StoryRegion> known = StoryRegion.in(at);
        regions.setChosen(known, at == null || !known.isEmpty() ? "" : at.name());
    }

    private void tellGaps(MarketPart shown) {
        Map<MarketScope.Part, String> now = new EnumMap<>(MarketScope.Part.class);
        if (scopes.scope() == Scope.THIS) for (MarketScope.Part one : MarketScope.Part.values()) now.put(one, "");
        else MarketParts.obstacle(shown).ifPresent(why -> now.put(MarketScope.Part.PLACE, why));
        gaps.keySet().retainAll(now.keySet());
        gaps.putAll(now);
    }

    private void tellSubject() {
        aboutSecurity.set(scopes.asked().scope() == Scope.THIS);
    }

    // --- Topics the user follows -----------------------------------------------------------------

    /** What was ordered here is on screen as soon as it was read. */
    private final class Ordered implements FollowInput.Answer {
        @Override public void followed(NewsSubscription order) {
            if (!closed) show(StoryScopes.Choice.of(order));
        }

        @Override public void refused(String why) {
            say("Thema nicht verfolgt: " + why);
        }
    }

    /** Asks for a topic below the button beside the search field, beginning with what the user searches or looks at. */
    private void follow() {
        String proposal = !search.getText().isBlank() ? search.getText() : scopes.scope() == Scope.THIS ? focus.label() : market.name().replace(",", "");
        following.openUnder(follow, proposal, answer);
    }

    /** What to search for to hear more of a story: the company it is about, or the words of its headline. */
    private String topicOf(NewsStory story) {
        List<StoryValues.Value> about = values.of(story, VALUES_IN_THE_READER).stream().filter(value -> story.about("", value.isin())).toList();
        return about.size() == 1 ? about.getFirst().name() : StoryTopic.of(shown(story));
    }

    private void cancel() {
        scopes.one().ifPresent(order -> following.cancel(getScene() == null ? null : getScene().getWindow(), order));
    }

    /** A topic was ordered, read or cancelled, here or by somebody else. */
    private void topicsChanged() {
        if (closed) return;
        StoryScopes.Choice before = StoryScopes.Choice.of(settings);
        StoryScopes.Choice now = scopes.show(before);
        if (!now.equals(before)) {
            say("„" + scopes.name() + "“ ist abbestellt");
            choose(settings.with(now.scope(), now.followed()));
        } else if (now.scope() == Scope.FOLLOWED) {
            nothing();
            tellState();
        }
    }

    private void translated() {
        if (closed) return;
        list.update();
        list.tellSeen();
        reader.write();
    }

    private void sessionChanged(ConnectionController.State now) {
        if (now == ConnectionController.State.CONNECTED) reader.readAgain();
        tellState();
    }

    /** The categories of the broker's site that occur, and those the user chose although no story of theirs is here now. */
    private void tellCategories() {
        Set<String> names = new java.util.TreeSet<>(java.text.Collator.getInstance(java.util.Locale.GERMAN));
        names.addAll(board.categories());
        settings.themes().forEach(theme -> StoryFilter.categoryIn(theme).ifPresent(names::add));
        Map<String, String> entries = new LinkedHashMap<>();
        names.forEach(name -> entries.put(StoryFilter.category(name), name));
        themes.group("Rubriken der comdirect", entries);
    }

    /** The first day of the chosen period; empty for all of them. */
    private Optional<LocalDate> firstDay() {
        return settings.period().start(desk.clock().instant(), desk.zone()).map(start -> start.atZone(desk.zone()).toLocalDate());
    }

    /** A longer period needs what was put away, and so does a topic that is seldom written about; a search looks for itself. */
    private void reachBack() {
        if (!search.getText().isBlank()) return;
        scopes.one().ifPresent(desk::reachBackFor);
        firstDay().filter(day -> day.isBefore(board.reach())).ifPresent(day -> {
            if (scopes.scope() == Scope.THIS) desk.reachBack(focus, day);
            else if (scopes.one().isEmpty()) desk.reachBack(day);
        });
    }

    /** Whoever reads on to the end of the list gets what was before it: older days, or older news on the security. */
    private void reachFurther() {
        Scope scope = scopes.scope();
        // A search has been through everything, and of a topic everything is here.
        if (board.loading() || !search.getText().isBlank() || settings.period() != NewsPeriod.ALL || scope == Scope.IMPORTANT && !narrowed() || scopes.one().isPresent()) return;
        Instrument chosen = instrument;
        Focus about = focus;
        if (scope == Scope.THIS && chosen != null) context.worker().execute(() -> desk.olderAbout(links.subject(chosen), about));
        else if (board.reach().isAfter(today().minusDays(NewsDesk.KEPT_DAYS - 1))) desk.reachBack(board.reach().minusDays(OLDER_DAYS));
    }

    private LocalDate today() {
        return desk.clock().instant().atZone(desk.zone()).toLocalDate();
    }

    // --- Reading ---------------------------------------------------------------------------------

    private boolean reading() {
        return place == Place.RIGHT ? !memory.state().closed() : open;
    }

    private void open(NewsStory story) {
        open = true;
        // From here the arrows go on, also when it was opened from a menu or by another window.
        list.mark(story);
        if (place == Place.RIGHT && memory.state().closed()) memory.change(state -> state.closed(false));
        read(story);
        arrange();
    }

    /** Shows a story the user wants to see; it is not new any more. */
    private void read(NewsStory story) {
        // Whoever opened one meanwhile does not want the one another window asked for any more.
        wanted = "";
        kept = true;
        reader.show(story);
        Set<String> ids = new LinkedHashSet<>(Set.of(story.id()));
        story.reports().forEach(report -> ids.add(report.id()));
        desk.look().opened(ids);
        list.update();
        changed();
    }

    private void openWanted() {
        if (wanted.isEmpty()) return;
        board.story(wanted).ifPresent(story -> {
            wanted = "";
            list.mark(null);
            if (list.indexOf(story).isPresent()) list.choose(story);
            open(story);
        });
    }

    /** @param byUser true when the user closed the article, so it stays closed in the next window too */
    private void close(boolean byUser) {
        open = false;
        if (byUser && place == Place.RIGHT) memory.change(state -> state.closed(true));
        arrange();
        list.requestFocus();
    }

    private Place place(double width, double height) {
        return switch (memory.state().reading()) {
            case RIGHT -> width >= RIGHT_AT_LEAST ? Place.RIGHT : Place.INSTEAD;
            case BELOW -> height >= BELOW_AT_LEAST ? Place.BELOW : Place.INSTEAD;
            case SELF -> width >= RIGHT_FROM ? Place.RIGHT : width >= BELOW_FROM && height >= BELOW_HIGH ? Place.BELOW : Place.INSTEAD;
        };
    }

    /** Gives list, article and filters their places for the room there is. */
    private void arrange() {
        if (closed || getWidth() <= 0 || getHeight() <= 0) return;
        Place before = place;
        place = place(getWidth(), getHeight());
        boolean reading = reading();
        if (reading && reader.story().isEmpty()) beginAgain();
        List<Node> parts = !reading ? List.of(list) : place == Place.INSTEAD ? List.of(reader) : List.of(list, reader);
        Orientation orientation = place == Place.BELOW ? Orientation.VERTICAL : Orientation.HORIZONTAL;
        boolean other = split.getOrientation() != orientation || !split.getItems().equals(parts);
        if (split.getOrientation() != orientation) split.setOrientation(orientation);
        if (!split.getItems().equals(parts)) {
            boolean focused = isFocused(list) || isFocused(reader);
            split.getItems().setAll(parts);
            if (focused) (parts.contains(list) ? list : reader).requestFocus();
        }
        if (other && parts.size() == 2) split.setDividerPositions(place == Place.RIGHT ? memory.state().right() : memory.state().below());
        if (other || before != place) {
            reader.setActions(place == Place.INSTEAD ? List.of(toList, previous, next) : List.of(),
                    place == Place.INSTEAD ? List.of(ask, topic, thesis) : List.of(ask, topic, thesis, shut));
        }
        boolean top = place != Place.INSTEAD || !reading;
        filters.setManaged(top);
        filters.setVisible(top);
        arrangeFilters();
        changed();
    }

    private static boolean isFocused(Node part) {
        return part.isFocusWithin();
    }

    /** All filters in one row, or in a narrow window behind a button, which shows whether one of them is on. */
    private void arrangeFilters() {
        // A long name of a topic leaves room to type in the search field.
        scopes.menu().setLongest(getWidth() < NARROW ? 16 : 28);
        double fixed = 4 * Ui.GAP + 2 * Ui.PADDING + (follow.isManaged() ? Ui.CONTROL_HEIGHT + Ui.GAP : 0);
        for (Region control : List.of(scopes.menu(), themes, regions, periods)) fixed += control.prefWidth(-1);
        boolean wide = getWidth() >= fixed + SEARCH_ROOM;
        if (wide != (themes.getParent() == row)) {
            if (wide) {
                second.getChildren().clear();
                row.getChildren().setAll(scopes.menu(), themes, regions, periods, search, follow);
            } else {
                row.getChildren().setAll(scopes.menu(), search, follow, more);
                second.getChildren().setAll(themes, regions, periods);
            }
        }
        boolean unfolded = !wide && more.isSelected();
        second.setManaged(unfolded);
        second.setVisible(unfolded);
        List<String> on = new ArrayList<>();
        if (!settings.themes().isEmpty()) on.add(themes.getText());
        if (narrowed() && market.place() != null) on.add(regions.getText());
        if (settings.period() != NewsPeriod.ALL) on.add(periods.getText());
        more.getStyleClass().remove("filter-on");
        if (!on.isEmpty()) more.getStyleClass().add("filter-on");
        more.getTooltip().setText(on.isEmpty() ? "Themen, Regionen und Zeitraum" : "Gefiltert: " + String.join(", ", on));
    }

    private void rememberDivider(MouseEvent event) {
        if (split.getItems().size() != 2 || !(event.getTarget() instanceof Node node) || !node.getStyleClass().contains("split-pane-divider")) return;
        double at = split.getDividerPositions()[0];
        memory.change(state -> place == Place.RIGHT ? state.right(at) : state.below(at));
    }

    /** Arrows page through the stories, the space bar scrolls the article and goes on to the next one at its end. */
    private void key(KeyEvent event) {
        if (event.isControlDown() || event.isAltDown() || event.isMetaDown() || event.isShortcutDown()) return;
        KeyCode code = event.getCode();
        boolean reading = reading();
        if (event.getTarget() instanceof TextInputControl) {
            if (code == KeyCode.ESCAPE && !search.getText().isEmpty()) search.setText("");
            else if (code == KeyCode.ESCAPE) list.requestFocus();
            else if (code == KeyCode.DOWN || code == KeyCode.ENTER) {
                list.requestFocus();
                if (list.chosen().isEmpty()) list.step(1);
                if (code == KeyCode.ENTER) list.chosen().ifPresent(this::open);
            } else return;
        } else if (code == KeyCode.DOWN || code == KeyCode.RIGHT && reading) {
            list.step(1);
        } else if (code == KeyCode.UP || code == KeyCode.LEFT && reading) {
            list.step(-1);
        } else if (code == KeyCode.SPACE && reading) {
            if (!reader.scroll(!event.isShiftDown())) list.step(event.isShiftDown() ? -1 : 1);
        } else if ((code == KeyCode.ENTER || code == KeyCode.SPACE) && !reading) {
            list.chosen().ifPresent(this::open);
        } else if (code == KeyCode.ESCAPE && reading && place != Place.RIGHT) {
            close(true);
        } else return;
        event.consume();
    }

    // --- Looking and being up to date ------------------------------------------------------------

    /** What came in since the user last looked is new; whoever left the program open overnight did not look. */
    private void tick() {
        if (closed) return;
        boolean here = onScreen();
        if (here && watching == null) watching = desk.watch();
        if (!here && watching != null) {
            watching.close();
            watching = null;
        }
        if (here && System.nanoTime() - touched < PRESENT_NANOS) desk.look().look(desk.clock().instant());
        if (here && (!java.util.Objects.equals(shownSince, desk.look().since().orElse(null)) || !today().equals(shownDay))) compute(!kept);
        changed();
        tellState();
    }

    private boolean onScreen() {
        Scene scene = getScene();
        Window window = scene == null ? null : scene.getWindow();
        if (window == null || !window.isShowing() || window instanceof Stage stage && stage.isIconified()) return false;
        for (Node node = this; node != null; node = node.getParent()) if (!node.isVisible()) return false;
        return getWidth() > 0 && getHeight() > 0;
    }

    private void say(String text) {
        message = text == null ? "" : text;
        messageAt = Instant.now();
        tellState();
    }

    private void tellState() {
        if (!message.isEmpty() && Duration.between(messageAt, Instant.now()).toSeconds() < 15) {
            status.setText(message);
            return;
        }
        message = "";
        Instant now = desk.clock().instant();
        List<String> parts = new ArrayList<>();
        List<NewsStory> found = page.found();
        boolean narrow = scopes.scope() == Scope.THIS || scopes.scope() == Scope.FOLLOWED || !search.getText().isBlank() || narrowed();
        if (!found.isEmpty()) parts.add((found.size() == 1 ? "1 Meldung" : found.size() + " Meldungen") + (narrow ? since(found, now) : ""));
        if (older.running()) parts.add("Wird gesucht");
        StoryScopes.Standing topics = scopes.standing().orElse(null);
        // A list of topics is as new as its topics; what the other sources say does not count there.
        Instant asOf = topics == null ? board.readAt() : topics.asOf();
        boolean outdated = topics != null ? topics.outdated() || !topics.trouble().isEmpty() : asOf != null && Duration.between(asOf, now).compareTo(OUTDATED) > 0;
        if (asOf != null) parts.add("Stand " + StoryTimes.brief(asOf, NewsTimePrecision.EXACT, now, desk.zone()));
        if (topics != null && scopes.reading()) parts.add("Wird gelesen");
        else if (topics == null && asOf == null && board.loading()) parts.add("Wird geladen");
        List<String> missing = topics == null ? missing() : List.of();
        if (topics != null && !topics.trouble().isEmpty()) parts.add(topics.trouble());
        if (!missing.isEmpty()) parts.add(missing.size() == 1 ? missing.getFirst() + " fehlt gerade" : missing.size() + " Quellen fehlen gerade");
        status.setText(String.join(" · ", parts));
        status.getStyleClass().remove("news-outdated");
        if (outdated) status.getStyleClass().add("news-outdated");
        String searched = searched();
        Tooltip details = new Tooltip((searched.isEmpty() ? "" : searched + "\n\n") + (topics == null ? sources() : topics.details()));
        details.setWrapText(true);
        details.setMaxWidth(WIDEST_TIP);
        status.setTooltip(details);
    }

    /** How far back the news on the security reach, so the user sees whether there may be more. */
    private String since(List<NewsStory> found, Instant now) {
        Instant first = found.stream().map(NewsStory::time).min(Instant::compareTo).orElse(now);
        return " seit " + StoryTimes.brief(first, NewsTimePrecision.DAY, now, desk.zone()).replace("Heute", "heute");
    }

    /** Sources that did not answer; the broker without a login is no failure, the line above says what helps. */
    private List<String> missing() {
        boolean signedIn = connection != null && connection.state() == ConnectionController.State.CONNECTED;
        return board.sources().stream().filter(NewsDesk.Source::failed).filter(source -> signedIn || !source.name().equals("comdirect"))
                .map(NewsDesk.Source::name).toList();
    }

    /** Every source with what it delivered, one per line. */
    private String sources() {
        Instant now = desk.clock().instant();
        StringBuilder text = new StringBuilder();
        for (NewsDesk.Source source : board.sources()) {
            if (!text.isEmpty()) text.append('\n');
            text.append(source.name()).append(": ");
            if (source.off()) text.append(source.trouble().isEmpty() ? "ausgeschaltet" : source.trouble());
            else {
                String at = source.asOf() == null ? "" : ", Stand " + StoryTimes.brief(source.asOf(), NewsTimePrecision.EXACT, now, desk.zone());
                text.append(source.failed() ? source.trouble() + at : source.reports() + (source.reports() == 1 ? " Meldung" : " Meldungen") + at);
            }
        }
        return text.isEmpty() ? "Noch keine Quelle gelesen" : text.toString();
    }

    // --- The menu of the window ------------------------------------------------------------------

    /** Everything about the news of this window that is not needed every day. */
    public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>(languageOptions());
        items.add(readingOptions());
        items.add(publisherOptions());
        items.add(new SeparatorMenuItem());
        items.addAll(exportOptions());
        MarketIntel intel = MarketIntel.get();
        if (intel.news() != null) {
            items.add(new SeparatorMenuItem());
            items.add(sourceOptions(intel));
        }
        return items;
    }

    /** Shows foreign headlines in German or as they were written; it holds for every window. */
    private List<MenuItem> languageOptions() {
        CheckMenuItem item = new CheckMenuItem("Überschriften auf Deutsch");
        item.setSelected(german.on());
        item.setOnAction(event -> german.on(item.isSelected()));
        String hint = german.obstacle().isEmpty() ? german.spentToday().map(cost -> "Heute " + cost).orElse("") : german.obstacle();
        if (hint.isEmpty()) return List.of(item);
        MenuItem note = new MenuItem(hint);
        note.setDisable(true);
        return List.of(item, note);
    }

    private Menu readingOptions() {
        Menu menu = new Menu("Artikel lesen");
        ToggleGroup group = new ToggleGroup();
        for (NewsWindowMemory.Reading reading : NewsWindowMemory.Reading.values()) {
            RadioMenuItem item = new RadioMenuItem(reading.label());
            item.setToggleGroup(group);
            item.setSelected(memory.state().reading() == reading);
            item.setOnAction(event -> memory.change(state -> state.reading(reading)));
            menu.getItems().add(item);
        }
        MenuTips.tip(menu.getItems().getFirst(), "Rechts neben der Liste, wo dafür Platz ist, sonst darunter oder an ihrer Stelle.");
        return menu;
    }

    /** The publishers of the stories at hand, the busiest first. */
    private Menu publisherOptions() {
        Menu menu = new Menu("Nur bestimmte Quellen");
        Map<String, Integer> counts = new LinkedHashMap<>();
        settings.sources().forEach(name -> counts.put(name, 0));
        board.stories().forEach(story -> story.publishers().forEach(name -> counts.merge(name, 1, Integer::sum)));
        MenuItem all = new MenuItem("Alle Quellen");
        all.setDisable(settings.sources().isEmpty());
        all.setOnAction(event -> choosePublishers(Set.of()));
        menu.getItems().addAll(all, new SeparatorMenuItem());
        counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER)))
                .filter(entry -> !entry.getKey().isBlank()).limit(PUBLISHERS).forEach(entry -> {
                    CheckMenuItem item = new CheckMenuItem(entry.getKey());
                    item.setSelected(settings.sources().contains(entry.getKey()));
                    item.setOnAction(event -> {
                        Set<String> chosen = new LinkedHashSet<>(settings.sources());
                        if (item.isSelected()) chosen.add(entry.getKey());
                        else chosen.remove(entry.getKey());
                        choosePublishers(chosen);
                    });
                    menu.getItems().add(item);
                });
        return menu;
    }

    private void choosePublishers(Set<String> names) {
        choose(settings.withSources(names));
    }

    /** The text of an article belongs to its publisher: it is printed when the user asks for it and never written to a file. */
    private List<MenuItem> exportOptions() {
        MenuItem article = ExportActions.item("Artikel drucken …", () -> reader.printable().ifPresent(values ->
                PrintPreview.show(ExportActions.window(this), values[0], area -> PrintPages.article(values[0], values[1], values[2], area))));
        article.setDisable(!reading() || reader.printable().isEmpty());
        MenuItem print = ExportActions.item("Schlagzeilen drucken …", () -> {
            CsvTable data = table(false);
            PrintPreview.show(ExportActions.window(this), "Nachrichten", area -> PrintPages.table("Nachrichten", data, area));
        });
        MenuItem csv = ExportActions.item("Schlagzeilen als CSV exportieren …", () -> CsvExportDialog.export(ExportActions.window(this), "Nachrichten", () -> table(true)));
        for (MenuItem item : List.of(print, csv)) item.setDisable(page.empty());
        return List.of(article, print, csv);
    }

    private CsvTable table(boolean addresses) {
        List<String> headers = new ArrayList<>(List.of("Zeit", "Art", "Überschrift", "Quellen", "Werte", "Kurs danach"));
        if (addresses) headers.add("Adresse");
        List<List<String>> rows = new ArrayList<>();
        Instant now = desk.clock().instant();
        for (NewsStory story : page.stories()) {
            List<String> cells = new ArrayList<>(List.of(StoryTimes.full(story.time(), story.lead().precision(), now, desk.zone()), story.label(), shown(story),
                    String.join(", ", story.publishers()), String.join(", ", values.of(story, VALUES_IN_THE_READER).stream().map(StoryValues.Value::name).toList()), moves(story)));
            if (addresses) cells.add(address(story));
            rows.add(cells);
        }
        return new CsvTable(headers, rows);
    }

    /** How far the securities went on the first trading day after a story, as far as anybody has looked: "Siemens −3,7 %". */
    private String moves(NewsStory story) {
        List<StoryValues.Value> measured = new ArrayList<>(values.of(story, VALUES_IN_THE_READER));
        if (measured.isEmpty()) values.market(story).ifPresent(measured::add);
        List<String> moves = new ArrayList<>();
        for (StoryValues.Value value : measured) {
            rowVoice.reaction(story, value).map(PriceReaction::first).ifPresent(first -> moves.add(value.name() + " " + ReactionText.move(first)));
        }
        return String.join(", ", moves);
    }

    /** Where the news come from: the user's choice of feeds and lists copied from a page that may not be read automatically. */
    private Menu sourceOptions(MarketIntel intel) {
        CombinedNews combined = intel.news();
        SymbolMatch symbol = instrument == null ? SymbolMatch.none("") : context.research().find(SymbolLookup.class).map(lookup -> lookup.symbolOf(instrument)).orElse(SymbolMatch.none(""));
        String label = combined.importLabel();
        MenuItem delivering = new MenuItem("Datenquellen öffnen");
        delivering.setDisable(onSources == null);
        delivering.setOnAction(event -> onSources.run());
        MenuItem feeds = new MenuItem("Feeds wählen …");
        feeds.setDisable(intel.feeds() == null);
        feeds.setOnAction(event -> MarketIntelUi.askFeeds(ExportActions.window(this)));
        MenuItem market = new MenuItem(label + "-Marktnachrichten aus der Zwischenablage einfügen");
        market.setOnAction(event -> paste(combined, null));
        MenuItem company = new MenuItem(label + "-Nachrichten zu " + (symbol.known() ? symbol.symbol() : "diesem Wert") + " aus der Zwischenablage einfügen");
        company.setDisable(!symbol.known());
        if (!symbol.known()) MenuTips.tip(company, "Dafür braucht das Programm das US-Symbol des Wertes.");
        company.setOnAction(event -> paste(combined, symbol));
        MenuItem page = new MenuItem(label + "-Seite im Browser öffnen");
        page.setOnAction(event -> MarketIntelUi.browse(symbol.known() ? com.aresstack.aitrader.adapter.finviz.news.FinvizNews.COMPANY_PAGE + symbol.symbol()
                : com.aresstack.aitrader.adapter.finviz.news.FinvizNews.MARKET_PAGE));
        MenuItem assign = new MenuItem("US-Symbol zuordnen …");
        assign.setDisable(instrument == null || instrument.isIndex());
        assign.setOnAction(event -> {
            if (MarketIntelUi.askSymbol(ExportActions.window(this), instrument, symbol)) readAgain(combined);
        });
        return new Menu("Quellen", null, delivering, feeds, new SeparatorMenuItem(), market, company, page, assign);
    }

    private void readAgain(CombinedNews combined) {
        combined.readAgain();
        desk.read();
    }

    /** Takes over a list the user copied in the browser. */
    private void paste(CombinedNews combined, SymbolMatch symbol) {
        Clipboard clipboard = Clipboard.getSystemClipboard();
        try {
            var items = com.aresstack.aitrader.adapter.finviz.news.FinvizNewsTable.read(clipboard.hasHtml() ? clipboard.getHtml() : null,
                    symbol == null ? null : symbol.symbol(), symbol != null && symbol.certain(), desk.clock().instant());
            combined.importListing(symbol == null ? null : symbol.symbol(), items);
            desk.read();
            say(items.size() + " Meldungen übernommen");
        } catch (RuntimeException failure) {
            say(failure.getMessage());
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        composing.forget();
        clock.stop();
        typed.stop();
        priced.stop();
        reactions.show(this, List.of());
        mirror.close();
        older.close();
        if (watching != null) watching.close();
        watching = null;
        subscriptions.forEach(Subscription::close);
        if (connection != null) connection.stateProperty().removeListener(session);
        if (getScene() != null) getScene().removeEventFilter(InputEvent.ANY, touch);
        texts.close();
        parts.close();
        worker.shutdown();
    }
}
