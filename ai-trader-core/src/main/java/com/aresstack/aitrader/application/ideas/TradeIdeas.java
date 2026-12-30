package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.ideas.depots.AdvisorDepots;
import com.aresstack.aitrader.application.ideas.depots.DepotReplay;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ProductPrice;
import com.aresstack.aitrader.domain.ideas.RefusedIdea;
import com.aresstack.aitrader.domain.ideas.TrackRecord;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * "What could I buy or sell right now?" The one answer for the window, the start page and the advisors.
 *
 * <p>{@link #board} returns at once what is known; {@link #refresh} works out a new answer and may take a while,
 * so it is called from a background thread. Ideas are proposals: nothing in here knows how to place an order.
 */
public final class TradeIdeas {
    /** Securities looked at closely in one run. */
    static final int SHORTLIST = 30;
    /** So long a proposal waits for a run that is under way. */
    private static final Duration PATIENCE = Duration.ofSeconds(20);
    private static final String BOARD = "board";
    private static final String CHOICES = "sources";
    private static final String BASIS = "basis";

    /**
     * Everything the ideas are made from.
     *
     * @param sources     where candidates come from, in the order they are listed to the user
     * @param products    finds the product that is really traded beside the calculated one
     * @param preferences what the user wants proposals for, asked anew for every run
     * @param positions   what the user holds, real and practice; may take a moment
     * @param authorName  what the user calls an author, e.g. "Handelsberater"
     */
    public record Parts(Clock clock, IdeaStore store, IdeaMarkets markets, IdeaFacts facts, IdeaPlanner planner, PositionAdvisor advisor,
                        List<IdeaSource> sources, IdeaProducts products, Supplier<IdeaPreferences> preferences, Supplier<List<HeldPosition>> positions,
                        Function<String, String> authorName) {
        public Parts {
            Objects.requireNonNull(clock, "clock");
            Objects.requireNonNull(store, "store");
            Objects.requireNonNull(markets, "markets");
            facts = facts == null ? IdeaFacts.none() : facts;
            planner = planner == null ? IdeaPlanner.none() : planner;
            Objects.requireNonNull(advisor, "advisor");
            sources = List.copyOf(sources);
            products = products == null ? IdeaProducts.none() : products;
            Objects.requireNonNull(preferences, "preferences");
            positions = positions == null ? List::of : positions;
            authorName = authorName == null ? id -> id : authorName;
        }
    }

    /**
     * How far a run is.
     *
     * @param step  what it is doing, in words the user reads: "Kurse von 500 Werten durchsehen"
     * @param total zero while nothing is counted yet
     */
    public record Progress(boolean running, String step, int done, int total) {
        static final Progress IDLE = new Progress(false, "", 0, 0);
    }

    /**
     * One idea source as the user sees it: what it is, what it achieved and how much it counts.
     *
     * @param results  what became of its ideas; {@code null} before the first one
     * @param measured what its rule achieved on old prices; {@code null} when that is not measured
     */
    public record SourceInfo(String id, String name, String description, SourceChoice choice, SourceWeight weight, IdeaResults.Line results, TrackRecord measured) {
    }

    /** What became of a proposal: the idea in the book, or why it was turned down. */
    public record Verdict(IdeaEntry entry, String refusal) {
        public boolean accepted() {
            return entry != null;
        }
    }

    private final Parts parts;
    private final IdeaBook book;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final ReentrantLock run = new ReentrantLock();
    private final Object changing = new Object();
    /** Ideas the user brought back since the last run began. */
    private final Set<String> wantedBack = ConcurrentHashMap.newKeySet();
    private volatile IdeaBoard board;
    private volatile Progress progress = Progress.IDLE;
    /** What the last run found, so that an advisor's proposal meets what the rules know about the same security; {@code null} before the first one. */
    private volatile Map<String, List<Candidate>> found;
    /** What the last run would have proposed if there were more places; none of it is written down. */
    private volatile List<TradeIdea> outdone = List.of();

    public TradeIdeas(Parts parts) {
        this.parts = Objects.requireNonNull(parts, "parts");
        this.book = new IdeaBook(parts.store(), parts.clock());
        this.board = parts.store().value(BOARD, IdeaBoard.class).orElse(IdeaBoard.empty());
    }

    // ---- reading

    /** The answer as it stands; never waits. */
    public IdeaBoard board() {
        return board;
    }

    public Progress progress() {
        return progress;
    }

    /** What the user wants proposals for, as it is set now. */
    public IdeaPreferences preferences() {
        return parts.preferences().get();
    }

    /** The idea book: every idea ever written down. */
    public IdeaBook book() {
        return book;
    }

    /** An idea of the book as it reads today, as long as it is among those one could follow. */
    public IdeaEntry today(IdeaEntry entry) {
        return board.idea(entry.idea().id()).map(shown -> entry.saying(shown.idea())).orElse(entry);
    }

    /** Why an idea of the book that still runs is not proposed at the moment, as a sentence without its full stop; empty for one that is, or that has ended. */
    public String absence(IdeaEntry entry) {
        IdeaBoard now = board;
        String id = entry.idea().id();
        if (!now.computed() || !entry.open() || entry.hidden() || now.idea(id).isPresent()) return "";
        if (held(now.positions(), entry)) return "Du hältst die Aktie, siehe „Halten oder Verkaufen“";
        String missed = IdeaFollower.missed(entry.idea(), entry.outcome(), IdeaSelection.RATIO);
        if (!missed.isEmpty()) return missed;
        return now.refused().stream().filter(one -> one.idea().equals(id)).map(RefusedIdea::reason).findFirst().orElse("Für andere spricht im Moment mehr");
    }

    /** The complete idea the last run had for a share without finding a place for it among the best. */
    public Optional<TradeIdea> outdone(IdeaSecurity security) {
        return outdone.stream().filter(idea -> idea.security().same(security)).findFirst();
    }

    /** What a rule saw in a share that has neither an idea nor a refusal; empty when no rule saw anything. */
    public Optional<Candidate> noticed(IdeaSecurity security) {
        Map<String, List<Candidate>> known = found;
        if (known == null) return Optional.empty();
        Function<String, SourceWeight> weights = weights();
        return known.getOrDefault(security.key(), List.of()).stream()
                .filter(candidate -> candidate.role() != Candidate.Role.SUPPORT && !candidate.reasons().isEmpty() && !weights.apply(candidate.source()).off())
                .max(Comparator.comparingInt(Candidate::points));
    }

    /** What the ideas achieved so far, by source and by author. */
    public IdeaResults results() {
        return IdeaResults.of(book.entries(), this::sourceName, parts.authorName());
    }

    /**
     * What each advisor made of the same play money with the ideas of the book; they buy the kind of product the user trades.
     * Reads prices, so not on the thread of a window.
     *
     * @param zone decides which day it is
     */
    public AdvisorDepots depots(ZoneId zone) {
        return DepotReplay.of(book.entries(), parts.markets(), parts.facts(), preferences().product(), zone);
    }

    /** What the user calls a source; ideas of a source that no longer exists keep its id. */
    public String sourceName(String id) {
        if (IdeaProposal.SOURCE.equals(id)) return "Vorschlag eines Beraters";
        return parts.sources().stream().filter(source -> source.id().equals(id)).map(IdeaSource::name).findFirst().orElse(id);
    }

    public String authorName(String id) {
        return parts.authorName().apply(id);
    }

    /** Whether a run looks at this security at all, with the markets the user has chosen. */
    public boolean covers(IdeaSecurity security) {
        return parts.markets().securities(preferences()).stream().anyMatch(security::same);
    }

    /** All idea sources with their results, in the order of the application. */
    public List<SourceInfo> sources() {
        IdeaResults results = results();
        Map<String, SourceChoice> choices = choices();
        List<SourceInfo> all = new ArrayList<>();
        for (IdeaSource source : parts.sources()) all.add(info(source.id(), source.name(), source.description(), choices, results, source.record().orElse(null)));
        all.add(info(IdeaProposal.SOURCE, sourceName(IdeaProposal.SOURCE), "Ideen, die ein Berater mit eigenen Belegen eingetragen hat.", choices, results, null));
        return all;
    }

    private static SourceInfo info(String id, String name, String description, Map<String, SourceChoice> choices, IdeaResults results, TrackRecord measured) {
        SourceChoice choice = choices.getOrDefault(id, SourceChoice.AUTOMATIC);
        IdeaResults.Line line = results.source(id).orElse(null);
        return new SourceInfo(id, name, description, choice, SourceWeight.of(line, choice), line, measured);
    }

    /** Called on the thread that changed something: a new board, progress, an idea put aside. Returns how to stop. */
    public Runnable listen(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void tell() {
        for (Runnable listener : listeners) listener.run();
    }

    // ---- the user's word

    public Optional<IdeaEntry> putAside(String id, Dislike reason) {
        Optional<IdeaEntry> changed = book.putAside(id, reason);
        changed.ifPresent(entry -> change(now -> withoutHidden(now, entry)));
        return changed;
    }

    /** Takes a {@link #putAside} back; the idea returns to the board when it still fits there. */
    public Optional<IdeaEntry> showAgain(String id) {
        Optional<IdeaEntry> changed = book.showAgain(id);
        changed.ifPresent(entry -> {
            wantedBack.add(id);
            change(now -> withBack(now, entry));
        });
        return changed;
    }

    /** Decides how much one source counts, or leaves it to its results again. */
    public void choose(String sourceId, SourceChoice choice) {
        Map<String, SourceChoice> changed = new TreeMap<>(choices());
        if (choice == null || choice == SourceChoice.AUTOMATIC) changed.remove(sourceId);
        else changed.put(sourceId, choice);
        parts.store().keep(CHOICES, new Choices(changed));
        tell();
    }

    /** The user's word on the sources, as it is stored. */
    public record Choices(Map<String, SourceChoice> sources) {
        public Choices {
            sources = sources == null ? Map.of() : Map.copyOf(sources);
        }
    }

    private Map<String, SourceChoice> choices() {
        return parts.store().value(CHOICES, Choices.class).map(Choices::sources).orElse(Map.of());
    }

    // ---- working it out

    /**
     * Works out a new board: follows the ideas of the book, asks every source, selects, looks at the positions.
     * Only one run at a time; a second caller gets the board as it stands. The old board stays until the new one
     * is complete, only the positions are shown as soon as they are ready.
     */
    public IdeaBoard refresh() {
        if (!run.tryLock()) return board;
        try {
            step("Depot ansehen", 0, 0);
            wantedBack.clear();
            IdeaBoard next = compute();
            change(before -> decided(next, before));
        } finally {
            progress = Progress.IDLE;
            run.unlock();
            tell();
        }
        return board;
    }

    /** Looks at the positions again, e.g. after a purchase; much quicker than a full run. */
    public IdeaBoard refreshPositions() {
        if (!run.tryLock()) return board;
        try {
            List<PositionAdvice> positions = advise(parts.positions().get());
            change(now -> withPositions(now, spoken(positions, now)));
        } finally {
            run.unlock();
        }
        return board;
    }

    private IdeaBoard compute() {
        Instant now = parts.clock().instant();
        IdeaPreferences preferences = parts.preferences().get();
        List<String> notes = new ArrayList<>();
        List<HeldPosition> held = held(notes);
        List<PositionAdvice> positions = advise(held);
        change(before -> withPositions(before, spoken(positions, before)));

        step("Frühere Ideen verfolgen", 0, 0);
        book.follow(parts.markets(), parts.facts());
        IdeaRun wide = new IdeaRun(now, preferences, note -> {
            if (!notes.contains(note)) notes.add(note);
        });
        // What is held is looked at as well, wherever it is traded: the same sources speak for keeping it or against.
        List<IdeaSecurity> mine = held.stream().map(HeldPosition::security).toList();
        List<IdeaSecurity> securities = with(parts.markets().securities(preferences), mine.stream());
        Pass pass = pass(IdeaSource.Stage.WIDE, wide, securities, this::load);
        List<Candidate> candidates = pass.candidates();

        IdeaSelection.Context context = context(now, preferences, held);
        List<IdeaSelection.Draft> drafts = IdeaSelection.drafts(wanted(candidates, preferences));
        List<IdeaSelection.Draft> few = IdeaSelection.shortlist(drafts, context, SHORTLIST);
        List<IdeaSecurity> close = few.stream().map(IdeaSelection.Draft::security).distinct().toList();
        // The ideas of the last days are judged by the news of today like the new ones.
        List<RefusedIdea> unwanted = new ArrayList<>();
        List<IdeaEntry> standing = standing(positions, unwanted(preferences, securities), unwanted);
        List<IdeaSecurity> closely = with(close, Stream.concat(mine.stream(), standing.stream().map(entry -> entry.idea().security())));
        Map<String, IdeaStock> stocks = new HashMap<>();
        for (IdeaSecurity security : closely) load(security).filter(stock -> stock.size() > 0).ifPresent(stock -> stocks.put(security.key(), stock));
        candidates.addAll(pass(IdeaSource.Stage.NARROW, wide, closely, security -> Optional.ofNullable(stocks.get(security.key()))).candidates());
        candidates = wanted(candidates, preferences);
        found = byKey(candidates);

        List<RefusedIdea> refused = new ArrayList<>();
        List<IdeaSelection.Contender> contenders = new ArrayList<>(today(standing, stocks, context, refused));
        Set<String> running = new HashSet<>(book.entries().stream().filter(IdeaEntry::open).map(entry -> entry.idea().openKey()).toList());
        List<WatchIdea> watch = new ArrayList<>();
        Set<String> chosenFew = new HashSet<>(close.stream().map(IdeaSecurity::key).toList());
        for (IdeaSelection.Draft draft : IdeaSelection.drafts(candidates)) {
            IdeaStock stock = stocks.get(draft.security().key());
            if (stock == null || !chosenFew.contains(draft.security().key())) continue;
            if (running.contains(draft.security().key() + "|" + draft.direction().name())) continue;
            IdeaSelection.Decision decision = IdeaSelection.decide(draft, stock, context);
            if (decision.idea() != null) contenders.add(IdeaSelection.Contender.fresh(decision.idea()));
            if (decision.refused() != null) refused.add(decision.refused());
            if (decision.watch() != null) watch.add(decision.watch());
        }
        refused.addAll(unwanted);
        List<IdeaEntry> buy = new ArrayList<>();
        List<IdeaSelection.Contender> best = IdeaSelection.choose(contenders), others = IdeaSelection.outdone(contenders, best);
        refused.addAll(0, others.stream().map(one -> IdeaSelection.outdone(one, best)).toList());
        outdone = others.stream().filter(IdeaSelection.Contender::fresh).map(one -> one.entry().idea()).toList();
        Map<String, TradeIdea> complete = withProducts(best.stream().filter(IdeaSelection.Contender::fresh).map(chosen -> chosen.entry().idea()).toList(),
                stocks, preferences);
        // The search for products takes a while; what the user put aside meanwhile stays away.
        Set<String> hidden = new HashSet<>();
        for (IdeaEntry entry : book.entries()) if (entry.hidden()) hidden.add(entry.idea().id());
        for (IdeaSelection.Contender chosen : best) {
            IdeaEntry entry = chosen.fresh() ? IdeaEntry.open(complete.get(chosen.entry().idea().id())) : chosen.entry();
            if (hidden.contains(entry.idea().id())) continue;
            if (!chosen.fresh() || book.write(entry.idea())) buy.add(entry);
        }
        Set<String> shown = new HashSet<>(buy.stream().map(entry -> entry.idea().security().key()).toList());
        watch.removeIf(one -> shown.contains(one.security().key()));
        watch.sort(Comparator.comparingInt(WatchIdea::points).reversed().thenComparingDouble(WatchIdea::distancePercent));
        if (watch.size() > IdeaSelection.MOST_WATCHED) watch.subList(IdeaSelection.MOST_WATCHED, watch.size()).clear();
        if (securities.isEmpty()) notes.add("Für die gewählten Märkte sind noch keine Aktien bekannt.");
        else if (pass.withPrices() == 0) notes.add("Zu den gewählten Märkten liegen noch keine Tageskurse vor. Sie werden im Hintergrund geladen, sobald du angemeldet bist.");
        else if (pass.withPrices() < securities.size() * 0.8) {
            notes.add("Erst zu " + pass.withPrices() + " von " + securities.size() + " Werten liegen Tageskurse vor, der Rest wird noch geladen.");
        }
        return new IdeaBoard(now, pass.session(), buy, spoken(positions, board), watch, refused, pass.withPrices(),
                (int) candidates.stream().filter(candidate -> candidate.role() != Candidate.Role.SUPPORT).map(candidate -> candidate.security().key())
                        .distinct().count(), notes);
    }

    private void step(String what, int done, int total) {
        progress = new Progress(true, what, done, total);
        tell();
    }

    /** The ideas by id, each with the product the user would really buy, when one is found; the calculated ones are there in any case. */
    private Map<String, TradeIdea> withProducts(List<TradeIdea> ideas, Map<String, IdeaStock> stocks, IdeaPreferences preferences) {
        Map<String, TradeIdea> complete = new LinkedHashMap<>();
        for (TradeIdea idea : ideas) complete.put(idea.id(), idea);
        if (ideas.isEmpty() || !preferences.product().derivative()) return complete;
        step("Passende " + preferences.product().label() + " suchen", 0, 0);
        List<TradeIdea> asked = new ArrayList<>();
        List<IdeaProducts.Wanted> wanted = new ArrayList<>();
        for (TradeIdea idea : ideas) {
            LocalDate today = MarketDays.today(idea.security().market(), parts.clock().instant());
            TypicalProducts.Need.of(stocks.get(idea.security().key()), idea.levels(), idea.horizon(), today, parts.facts()).ifPresent(need -> {
                asked.add(idea);
                wanted.add(new IdeaProducts.Wanted(idea.security(), need));
            });
        }
        try {
            List<Optional<IdeaProduct>> found = parts.products().find(preferences.product(), wanted);
            for (int i = 0; i < asked.size(); i++) {
                TradeIdea idea = asked.get(i);
                found.get(i).ifPresent(product -> complete.put(idea.id(), idea.with(product)));
            }
        } catch (RuntimeException failure) {
            System.getLogger(TradeIdeas.class.getName()).log(System.Logger.Level.WARNING, "Zu den Ideen wurden keine Produkte gesucht.", failure);
        }
        return complete;
    }

    /**
     * Looks for what an open idea can be followed with at the prices of this moment; see {@link IdeaProducts#follow}. Reads
     * the stored prices of the share first, so call it on a worker.
     */
    public Subscription products(TradeIdea idea, Consumer<List<IdeaProduct>> then) {
        LocalDate today = MarketDays.today(idea.security().market(), parts.clock().instant());
        LocalDate ends = IdeaText.ends(idea);
        return load(idea.security()).flatMap(stock -> TypicalProducts.Need.of(stock, idea.levels(), idea.horizon(), today, parts.facts()))
                .map(need -> need.until(ends.isAfter(today) ? ends : today.plusDays(1)))
                .map(need -> parts.products().follow(new IdeaProducts.Wanted(idea.security(), need), idea.products(), then)).orElse(() -> { });
    }

    /**
     * Whether a product an idea can be followed with costs more than usual, and what is left at the target once the share has
     * calmed down; empty for a calculated product. Reads the stored prices of the share, so call it on a worker.
     */
    public Optional<ProductPrice> price(TradeIdea idea, IdeaProduct product) {
        if (product.typical()) return Optional.empty();
        return parts.facts().fluctuation(idea.security()).flatMap(past -> ProductPrice.of(product, idea.levels(), past));
    }

    // ---- the ideas of the last days

    /**
     * Those one could still follow, going by nothing but their marks.
     *
     * @param unwanted why the user has no use for an idea; empty while it fits
     * @param refused  takes up the ones without a use
     */
    private List<IdeaEntry> standing(List<PositionAdvice> positions, Function<TradeIdea, String> unwanted, List<RefusedIdea> refused) {
        List<IdeaEntry> standing = new ArrayList<>();
        for (IdeaEntry entry : book.entries()) {
            TradeIdea idea = entry.idea();
            if (!entry.open() || entry.hidden() || held(positions, entry) || !IdeaFollower.followable(idea, entry.outcome(), IdeaSelection.RATIO)) continue;
            String reason = unwanted.apply(idea);
            if (reason.isEmpty()) standing.add(entry);
            else refused.add(new RefusedIdea(idea.security(), "Nicht gewählt", reason, idea.sources(), idea.id()));
        }
        return standing;
    }

    /** What "Mein Handel" has against an idea by now. An advisor's one was wanted for its share and its holding time. */
    private Function<TradeIdea, String> unwanted(IdeaPreferences preferences, List<IdeaSecurity> looked) {
        Set<String> homes = parts.markets().choices().stream().filter(market -> preferences.markets().contains(market.code())).map(IdeaMarkets.Market::homeMarket)
                .collect(Collectors.toSet());
        return idea -> {
            if (idea.direction() == IdeaDirection.FALLING && !preferences.falling()) return "In „Mein Handel“ sind nur steigende Kurse gewählt";
            if (idea.byAdvisor()) return "";
            if (!preferences.horizons().contains(idea.horizon())) return "In „Mein Handel“ ist eine andere Haltedauer gewählt";
            boolean there = homes.isEmpty() || homes.contains(idea.security().market()) || looked.stream().anyMatch(idea.security()::same);
            return there ? "" : "In „Mein Handel“ ist ihr Markt nicht gewählt";
        };
    }

    /** The ideas of the last days as they read today; what the rules would no longer propose is named among the refused. */
    private List<IdeaSelection.Contender> today(List<IdeaEntry> entries, Map<String, IdeaStock> stocks, IdeaSelection.Context context, List<RefusedIdea> refused) {
        IdeaBasis before = parts.store().value(BASIS, IdeaBasis.class).orElse(IdeaBasis.NONE);
        IdeaBasis basis = before.next(parts.sources().stream().collect(Collectors.toMap(IdeaSource::id, IdeaSource::basis)),
                book.entries().stream().filter(IdeaEntry::open).map(IdeaEntry::idea).toList());
        List<IdeaSelection.Contender> contenders = new ArrayList<>();
        Set<String> confirmed = new HashSet<>();
        for (IdeaEntry entry : entries) {
            String id = entry.idea().id(), security = entry.idea().security().key();
            boolean early = basis.early().contains(id);
            Optional<IdeaEntry> shown = board.idea(id);
            IdeaEntry today = shown.map(known -> entry.saying(known.idea())).orElse(entry);
            if (stocks.containsKey(security)) {
                IdeaSelection.Decision decision = StandingIdea.today(today.idea(), found.getOrDefault(security, List.of()), stocks.get(security), context, early);
                if (decision.idea() == null) {
                    refused.add(decision.refused());
                    continue;
                }
                confirmed.add(id);
                today = entry.saying(decision.idea());
            }
            contenders.add(IdeaSelection.Contender.standing(today, shown.isPresent() && !early));
        }
        IdeaBasis after = basis.without(confirmed);
        if (!after.equals(before)) parts.store().keep(BASIS, after);
        return contenders;
    }

    private record Pass(List<Candidate> candidates, int withPrices, LocalDate session) {
    }

    /** Shows securities to all sources of one stage, each once, and collects what they found. */
    private Pass pass(IdeaSource.Stage stage, IdeaRun about, Collection<IdeaSecurity> securities, Function<IdeaSecurity, Optional<IdeaStock>> load) {
        Map<IdeaSource, IdeaSource.Search> searches = new LinkedHashMap<>();
        Map<String, SourceChoice> choices = choices();
        for (IdeaSource source : parts.sources()) {
            if (source.stage() != stage || choices.get(source.id()) == SourceChoice.OFF) continue;
            guarded(source, about, () -> {
                searches.put(source, source.begin(about));
                return null;
            });
        }
        int done = 0, withPrices = 0;
        LocalDate newest = null;
        for (IdeaSecurity security : securities) {
            if (Thread.currentThread().isInterrupted()) break;
            boolean wide = stage == IdeaSource.Stage.WIDE;
            if (done++ % (wide ? 10 : 1) == 0) step(wide ? "Kurse durchsehen" : "Auffällige Werte genauer ansehen", done - 1, securities.size());
            Optional<IdeaStock> stock = load.apply(security).filter(known -> known.size() > 0);
            if (stock.isEmpty()) continue;
            withPrices++;
            LocalDate session = stock.get().last().orElseThrow().session();
            if (newest == null || session.isAfter(newest)) newest = session;
            for (Map.Entry<IdeaSource, IdeaSource.Search> search : List.copyOf(searches.entrySet())) {
                boolean fine = guarded(search.getKey(), about, () -> {
                    search.getValue().look(stock.get());
                    return true;
                }) != null;
                if (!fine) searches.remove(search.getKey());
            }
        }
        List<Candidate> candidates = new ArrayList<>();
        searches.forEach((source, search) -> {
            List<Candidate> mine = guarded(source, about, search::finish);
            if (mine != null) candidates.addAll(mine);
        });
        return new Pass(candidates, withPrices, newest);
    }

    /** One source that fails is left out and named; the others go on. */
    private static <T> T guarded(IdeaSource source, IdeaRun about, Supplier<T> work) {
        try {
            return work.get();
        } catch (RuntimeException failure) {
            System.getLogger(TradeIdeas.class.getName()).log(System.Logger.Level.WARNING, "Ideenquelle „" + source.name() + "“ ist ausgefallen.", failure);
            about.note().accept("„" + source.name() + "“ konnte dieses Mal nicht ausgewertet werden.");
            return null;
        }
    }

    private Optional<IdeaStock> load(IdeaSecurity security) {
        return parts.markets().bars(security).map(bars -> IdeaStock.of(security, bars.days(), bars.homeVolume(), parts.clock().instant()));
    }

    /** Without the directions the user does not want. */
    private static List<Candidate> wanted(List<Candidate> candidates, IdeaPreferences preferences) {
        return new ArrayList<>(candidates.stream()
                .filter(candidate -> candidate.direction() == IdeaDirection.RISING || preferences.falling()).toList());
    }

    private static Map<String, List<Candidate>> byKey(List<Candidate> candidates) {
        Map<String, List<Candidate>> grouped = new HashMap<>();
        for (Candidate candidate : candidates) grouped.computeIfAbsent(candidate.security().key(), key -> new ArrayList<>()).add(candidate);
        return grouped;
    }

    private IdeaSelection.Context context(Instant now, IdeaPreferences preferences, List<HeldPosition> held) {
        return new IdeaSelection.Context(now, preferences, parts.facts(), parts.planner(), this::sourceName, weights(),
                book.entries().stream().filter(IdeaEntry::hidden).toList(),
                new HashSet<>(held.stream().map(position -> position.security().key()).toList()), book::newId);
    }

    /** How much each source counts at the moment. */
    private Function<String, SourceWeight> weights() {
        Map<String, SourceChoice> choices = choices();
        IdeaResults results = results();
        Map<String, SourceWeight> weights = new HashMap<>();
        return id -> weights.computeIfAbsent(id, key -> SourceWeight.of(results.source(key).orElse(null), choices.getOrDefault(key, SourceChoice.AUTOMATIC)));
    }

    // ---- positions

    private List<HeldPosition> held(List<String> notes) {
        try {
            return parts.positions().get();
        } catch (RuntimeException failure) {
            notes.add("Das Depot war gerade nicht lesbar.");
            return List.of();
        }
    }

    private static List<IdeaSecurity> with(List<IdeaSecurity> some, Stream<IdeaSecurity> more) {
        Map<String, IdeaSecurity> all = new LinkedHashMap<>();
        Stream.concat(some.stream(), more).forEach(security -> all.putIfAbsent(security.key(), security));
        return List.copyOf(all.values());
    }

    /** The advice of the rules with what the sources say about the shares. Before they have been asked that of the last time stays. */
    private List<PositionAdvice> spoken(List<PositionAdvice> positions, IdeaBoard before) {
        Map<String, List<Candidate>> said = found;
        if (said == null) {
            Set<String> sources = new HashSet<>(parts.sources().stream().map(IdeaSource::id).toList());
            return positions.stream().map(advice -> HoldingVoices.remembered(advice, before.positions(), sources)).toList();
        }
        Function<String, SourceWeight> weights = weights();
        return positions.stream().map(advice -> HoldingVoices.with(advice, said.getOrDefault(advice.position().security().key(), List.of()), parts.advisor()::says, weights)).toList();
    }

    private List<PositionAdvice> advise(List<HeldPosition> held) {
        List<PositionAdvice> advice = new ArrayList<>();
        for (HeldPosition position : held) {
            Optional<IdeaStock> stock = load(position.security()).filter(known -> known.size() > 0);
            LocalDate today = MarketDays.today(position.security().market(), parts.clock().instant());
            List<IdeaDate> dates = parts.facts().dates(position.security(), today, today.plusDays(30)).dates();
            advice.add(parts.advisor().advise(position, stock, dates));
        }
        advice.sort(Comparator.comparing(PositionAdvice::action).thenComparing(one -> one.position().label()));
        return advice;
    }

    // ---- proposals of others

    /**
     * Enters somebody else's idea into the book, after the same exclusions and the same count of points as every
     * other. What the rules know about the security, for and against, is taken into account. Waits for a run that is
     * under way, so that neither overwrites what the other found.
     */
    public Verdict propose(IdeaProposal proposal) {
        boolean alone = false;
        try {
            alone = run.tryLock(PATIENCE.toMillis(), TimeUnit.MILLISECONDS);
            return check(proposal);
        } catch (InterruptedException given) {
            Thread.currentThread().interrupt();
            return new Verdict(null, "Der Vorschlag wurde abgebrochen.");
        } finally {
            if (alone) run.unlock();
        }
    }

    private Verdict check(IdeaProposal proposal) {
        IdeaSecurity security = proposal.security();
        IdeaPreferences preferences = parts.preferences().get();
        if (proposal.direction() == IdeaDirection.FALLING && !preferences.falling()) return new Verdict(null, "In „Mein Handel“ sind nur steigende Kurse gewählt.");
        if (book.open(security).filter(entry -> entry.idea().direction() == proposal.direction()).isPresent()) {
            return new Verdict(null, "Zu " + security.name() + " läuft schon eine Idee.");
        }
        Optional<IdeaStock> stock = load(security).filter(known -> known.size() > 0);
        if (stock.isEmpty()) return new Verdict(null, "Zu " + security.name() + " sind keine Tageskurse bekannt.");
        IdeaSelection.Context context = context(parts.clock().instant(), preferences, board.positions().stream().map(PositionAdvice::position).toList()).over(proposal.horizon());
        SourceWeight weight = context.weights().apply(IdeaProposal.SOURCE);
        if (weight.off()) return new Verdict(null, "Vorschläge von Beratern zählen gerade nicht. " + weight.why() + ".");
        Candidate.Builder lead = Candidate.lead(IdeaProposal.SOURCE, security, proposal.direction(), proposal.horizon()).lapses(proposal.lapses());
        proposal.reasons().forEach(lead::because);
        proposal.objections().forEach(lead::but);
        if (proposal.stop() != null || proposal.target() != null) {
            Optional<IdeaPlanner.Plan> plan = parts.planner().plan(stock.get(), proposal.direction(), proposal.horizon());
            var stop = proposal.stop() != null ? proposal.stop() : plan.map(known -> known.levels().stop()).orElse(null);
            var target = proposal.target() != null ? proposal.target() : plan.map(known -> known.levels().target()).orElse(null);
            if (stop == null || target == null) return new Verdict(null, "Aus dem Kursverlauf ergeben sich kein Stopp und kein Ziel, bitte beides angeben.");
            try {
                lead.levels(new PriceLevels(stock.get().price().orElseThrow(), stop, target));
            } catch (IllegalArgumentException wrongSide) {
                return new Verdict(null, "Stopp und Ziel passen nicht zum Kurs von "
                        + IdeaText.price(stock.get().price().orElseThrow(), security.currency()) + ".");
            }
        }
        List<Candidate> all = new ArrayList<>();
        all.add(lead.build());
        // The rules' own leads only support here: the idea is the advisor's.
        for (Candidate known : found == null ? List.<Candidate>of() : found.getOrDefault(security.key(), List.of())) {
            if (known.direction() != proposal.direction() || known.role() == Candidate.Role.WATCH) continue;
            all.add(new Candidate(known.source(), known.security(), known.direction(), Candidate.Role.SUPPORT, known.horizon(), null, "",
                    known.reasons(), known.objections(), known.dates(), null, null));
        }
        IdeaSelection.Decision decision = IdeaSelection.decide(IdeaSelection.drafts(all).get(0), stock.get(), context);
        if (decision.idea() == null) return new Verdict(null, decision.refused().rule() + ": " + decision.refused().reason() + ".");
        TradeIdea written = decision.idea().by(proposal.author());
        TradeIdea idea = withProducts(List.of(written), Map.of(security.key(), stock.get()), preferences).get(written.id());
        if (!book.write(idea)) return new Verdict(null, "Zu " + security.name() + " läuft schon eine Idee.");
        IdeaEntry entry = book.entry(idea.id()).orElseThrow();
        change(now -> {
            List<IdeaSelection.Contender> contenders = new ArrayList<>(now.buy().stream().map(known -> IdeaSelection.Contender.standing(known, true)).toList());
            contenders.add(IdeaSelection.Contender.standing(entry, true));
            return with(now, IdeaSelection.choose(contenders).stream().map(IdeaSelection.Contender::entry).toList());
        });
        return new Verdict(entry, "");
    }

    // ---- the board

    /**
     * Makes the next board out of the one that stands at this very moment. Working one out takes a while, and what the user decides
     * meanwhile must not be lost.
     */
    private void change(UnaryOperator<IdeaBoard> how) {
        synchronized (changing) {
            IdeaBoard next = how.apply(board);
            board = next;
            if (next.computed()) parts.store().keep(BOARD, next);
        }
        tell();
    }

    /** A board that was just worked out, with what the user has put aside or brought back since that began. */
    private IdeaBoard decided(IdeaBoard next, IdeaBoard before) {
        Set<String> hidden = new HashSet<>();
        for (IdeaEntry entry : book.entries()) if (entry.hidden()) hidden.add(entry.idea().id());
        IdeaBoard decided = with(next, next.buy().stream().filter(entry -> !hidden.contains(entry.idea().id())).toList());
        for (IdeaEntry entry : before.buy()) if (wantedBack.contains(entry.idea().id())) decided = withBack(decided, entry);
        return decided;
    }

    /** With an idea in its place again, unless it no longer fits there. */
    private static IdeaBoard withBack(IdeaBoard board, IdeaEntry entry) {
        if (entry.hidden() || held(board.positions(), entry) || !IdeaFollower.followable(entry.idea(), entry.outcome(), IdeaSelection.RATIO)) return board;
        List<IdeaEntry> buy = new ArrayList<>(board.buy());
        if (buy.stream().anyMatch(known -> known.idea().id().equals(entry.idea().id()))) return board;
        buy.add(entry);
        buy.sort(Comparator.comparingInt((IdeaEntry one) -> one.idea().points()).reversed());
        return with(board, buy.subList(0, Math.min(IdeaSelection.MOST, buy.size())));
    }

    private static IdeaBoard with(IdeaBoard board, List<IdeaEntry> buy) {
        return new IdeaBoard(board.computedAt(), board.session(), buy, board.positions(), board.watch(), board.refused(), board.looked(),
                board.candidates(), board.notes());
    }

    /** What the user holds by now is nothing to buy any more; the idea is followed to its end in the book all the same. */
    private static IdeaBoard withPositions(IdeaBoard board, List<PositionAdvice> positions) {
        return new IdeaBoard(board.computedAt(), board.session(), board.buy().stream().filter(entry -> !held(positions, entry)).toList(), positions, board.watch(),
                board.refused(), board.looked(), board.candidates(), board.notes());
    }

    private static boolean held(List<PositionAdvice> positions, IdeaEntry entry) {
        return positions.stream().anyMatch(advice -> advice.position().security().same(entry.idea().security()));
    }

    private static IdeaBoard withoutHidden(IdeaBoard board, IdeaEntry hidden) {
        return with(board, board.buy().stream().filter(entry -> !entry.idea().id().equals(hidden.idea().id())).toList());
    }
}
