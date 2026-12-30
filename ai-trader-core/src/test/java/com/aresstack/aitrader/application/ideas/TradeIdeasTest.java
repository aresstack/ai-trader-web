package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.HeldProduct;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.EVENING;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.TODAY;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.at;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.bar;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.d;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.flat;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.idea;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.ideas;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.lead;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.reason;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.share;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.source;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.support;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The whole way: from the sources to the board, into the book, and what becomes of an idea there. */
class TradeIdeasTest {
    private static final IdeaSecurity A = share("A", "Maschinenbau"), B = share("B", "Software");
    private static final PriceLevels GOOD = PriceLevels.of(100, 95, 112);

    private final InMemoryIdeaStore store = new InMemoryIdeaStore();
    private final IdeaFixtures.Markets markets = new IdeaFixtures.Markets().with(A, flat(TODAY, 80, 100)).with(B, flat(TODAY, 80, 100));

    private static List<IdeaSource> sources() {
        return List.of(source("kurs", IdeaSource.Stage.WIDE, List.of(lead("kurs", A, 30, GOOD), lead("kurs", B, 32, GOOD))),
                source("branche", IdeaSource.Stage.NARROW, List.of(support("branche", A, ReasonOrigin.SECTOR, 12))));
    }

    @Test void anIdeaIsShownWrittenDownAndNeverOpenTwice() {
        TradeIdeas ideas = ideas(at(EVENING), store, markets, IdeaFacts.none(), sources());

        IdeaBoard board = ideas.refresh();

        assertEquals(List.of("Demo A AG"), board.buy().stream().map(entry -> entry.idea().security().name()).toList());
        assertEquals(List.of("Demo B AG: Zu wenig spricht dafür"), board.refused().stream().map(one -> one.security().name() + ": " + one.rule()).toList());
        assertEquals(2, board.looked());
        assertEquals(1, ideas.book().entries().size());

        ideas.refresh();
        ideas.refresh();

        assertEquals(1, ideas.book().entries().size(), "the same idea stays one idea");
        assertEquals(1, ideas.board().buy().size());
    }

    @Test void everyNewIdeaCarriesTheProductsItCanBeFollowedWith() {
        List<String> asked = new ArrayList<>();
        IdeaProducts search = (kind, wanted) -> wanted.stream().map(one -> {
            asked.add(kind + " " + one.security().name());
            var typical = TypicalProducts.of(kind, one.need()).orElseThrow();
            var ref = new com.aresstack.aitrader.domain.trading.InstrumentRef("", "DEMO01", "XX00000DEMO1", "Demo-Call");
            var terms = typical.terms();
            return java.util.Optional.of(new IdeaProduct(kind, new DerivativeTerms(ref, terms.type(), terms.underlying(), terms.underlyingCurrency(),
                    terms.settlementCurrency(), terms.strike(), terms.cap(), terms.barrier(), terms.ratio(), terms.valuationDate(), terms.maturity(), null,
                    false, false, "Demobank", java.util.Set.of(), "", null), typical.euros(), typical.volatility(), typical.rate(), typical.day(),
                    typical.share(), typical.price(), typical.spread(), typical.until(), typical.atTarget(), typical.atStop()));
        }).toList();
        TradeIdeas ideas = new TradeIdeas(new TradeIdeas.Parts(at(EVENING), store, markets, IdeaFacts.none(), IdeaPlanner.none(), IdeaFixtures.PATIENT,
                sources(), search, () -> IdeaPreferences.of(List.of("demo")), List::of, id -> id));

        TradeIdea idea = ideas.refresh().buy().get(0).idea();

        assertEquals(List.of("WARRANT Demo A AG"), asked, "only for the product the user buys, and only for what is shown");
        assertEquals("Demobank", idea.product(TraderProfile.Product.WARRANT).orElseThrow().terms().issuer());
        assertTrue(idea.product(TraderProfile.Product.KNOCK_OUT).orElseThrow().typical(), "the other kinds are calculated");
        assertEquals(idea, ideas.book().entries().get(0).idea(), "written down with its products");
        assertEquals(4, idea.products().size());
    }

    /** One run after the other on the same book, each with what the two sources say by then. */
    private TradeIdeas run(long cases, List<Candidate> chart, Candidate... others) {
        IdeaFixtures.Markets known = new IdeaFixtures.Markets();
        for (String letter : List.of("P", "Q", "R", "S")) known.with(share(letter, "Software"), flat(TODAY, 80, 100));
        TradeIdeas ideas = ideas(at(EVENING), store, known, IdeaFacts.none(), List.of(source("kurs", IdeaSource.Stage.WIDE, chart, cases),
                source("branche", IdeaSource.Stage.NARROW, List.of(others))));
        ideas.refresh();
        return ideas;
    }

    private static Candidate chart(String letter, int points) {
        return lead("kurs", share(letter, "Software"), points, GOOD);
    }

    private static Candidate branch(String letter) {
        return support("branche", share(letter, "Software"), ReasonOrigin.SECTOR, 12);
    }

    /** The program begins with a year of prices and reads the others in the background; what came up on that year must not block better ideas for days. */
    @Test void whatWasMeasuredOnLittleGivesWayAsSoonAsMoreIsKnown() {
        Candidate[] branch = {branch("P"), branch("Q"), branch("R")};

        assertEquals(List.of("Demo P AG", "Demo Q AG"), names(run(127, List.of(chart("P", 34), chart("Q", 30)), branch)));
        assertEquals(List.of("Demo P AG", "Demo Q AG"), names(run(200, List.of(chart("P", 34), chart("Q", 30), chart("R", 36)), branch)), "two per branch, and those on show are ahead");
        assertEquals(List.of("Demo R AG", "Demo P AG"), names(run(1859, List.of(chart("P", 34), chart("Q", 30), chart("R", 36)), branch)));
        assertEquals(List.of("Demo R AG", "Demo P AG"), names(run(1859, List.of(chart("P", 34), chart("Q", 41), chart("R", 36)), branch)), "and then those are ahead");
        assertEquals(3, store.entries().size(), "what was shown once stays in the book");
    }

    /** The same share, measured on far more, is worth fewer points; what stood there before does not lift it. */
    @Test void whatWasFoundOnLittleCountsWhatItCountsToday() {
        run(127, List.of(chart("P", 60)), branch("P"));
        TradeIdeas ideas = run(1859, List.of(chart("P", 31), chart("Q", 38), chart("R", 35)), branch("P"), branch("Q"), branch("R"));
        assertEquals(List.of("Demo Q AG", "Demo R AG"), names(ideas));
        IdeaEntry first = ideas.book().open(share("P", "Software")).orElseThrow();
        assertEquals("50 Punkte, aus der Branche Software stehen aber schon zwei unter „Kaufen“", ideas.absence(first));
        assertEquals(List.of("Demo P AG: " + IdeaSelection.OUTDONE), ideas.board().refused().stream().map(one -> one.security().name() + ": " + one.rule()).toList());
        assertTrue(ideas.outdone(first.idea().security()).isEmpty(), "it is in the book already");
    }

    @Test void whatFoundNoPlaceMovesUpAsSoonAsOneIsFree() {
        TradeIdeas ideas = run(1859, List.of(chart("P", 40), chart("Q", 38), chart("R", 36)), branch("P"), branch("Q"), branch("R"));
        assertEquals(List.of("Demo P AG", "Demo Q AG"), names(ideas));
        TradeIdea third = ideas.outdone(share("R", "Software")).orElseThrow();
        assertEquals("Grund aus kurs", third.summary());
        assertTrue(ideas.book().entry(third.id()).isEmpty(), "nobody has seen it yet");

        ideas.putAside(ideas.board().buy().getFirst().idea().id(), Dislike.NOT_NOW);
        assertEquals(List.of("Demo Q AG", "Demo R AG"), names(ideas.refresh()));
        assertTrue(ideas.outdone(share("R", "Software")).isEmpty());
    }

    @Test void whatWasFoundOnLittleAndIsNotFoundAgainLeavesTheList() {
        run(127, List.of(chart("P", 34)), branch("P"));
        TradeIdeas ideas = run(1859, List.of(chart("Q", 30)), branch("P"), branch("Q"));

        assertEquals(List.of("Demo Q AG"), names(ideas));
        IdeaEntry first = ideas.book().open(share("P", "Software")).orElseThrow();
        assertEquals("An mehr Kursen gemessen findet die Regel die Aktie nicht mehr", ideas.absence(first));
        assertEquals(List.of("Demo Q AG", "Demo P AG"), names(run(1859, List.of(chart("P", 28), chart("Q", 30)), branch("P"), branch("Q"))), "found again the next time");
    }

    // ---- the ideas of the last days

    /** News, figures and prices of today decide about the ideas of the last days as they do about new ones. */
    @Test void anIdeaOnShowIsReadWithTheNewsOfToday() {
        String id = run(500, List.of(chart("P", 34)), branch("P")).board().buy().getFirst().idea().id();
        Candidate warning = Candidate.support("branche", share("P", "Software"), IdeaDirection.RISING).because(reason("branche", ReasonOrigin.SECTOR, "Stütze aus branche", 12))
                .but(reason("branche", ReasonOrigin.SECTOR, "Die Branche fällt zurück", 6)).build();

        // The price has moved on since, its rule does not strike any more.
        TradeIdeas ideas = run(500, List.of(), warning);
        IdeaEntry shown = ideas.board().buy().getFirst();
        assertEquals(id, shown.idea().id());
        assertEquals("Die Branche fällt zurück", shown.idea().objections().getFirst().text());
        assertEquals("Grund aus kurs", shown.idea().summary());
        IdeaEntry written = ideas.book().entry(id).orElseThrow();
        assertTrue(written.idea().objections().stream().noneMatch(one -> one.text().contains("Branche")), "the book keeps what was proposed");
        assertEquals(shown, ideas.today(written));
        assertEquals("", ideas.absence(written));

        assertEquals(shown.idea(), run(500, List.of()).board().buy().getFirst().idea(), "nothing new, and nothing is forgotten");
    }

    @Test void quarterlyFiguresTakeAnIdeaOffTheListUntilTheyAreOut() {
        TradeIdeas ideas = ideas(at(EVENING), store, markets, IdeaFacts.none(), sources());
        IdeaEntry entry = ideas.refresh().buy().getFirst();
        IdeaFacts due = new IdeaFacts() {
            @Override public Dates dates(IdeaSecurity security, LocalDate from, LocalDate to) {
                return new Dates(List.of(), TODAY.plusDays(1));
            }
        };

        ideas = ideas(at(EVENING), store, markets, due, sources());
        assertTrue(ideas.refresh().buy().isEmpty());
        assertEquals("Quartalszahlen morgen, der Kurs kann über Stopp und Ziel springen", ideas.absence(entry));
        assertTrue(ideas.book().entry(entry.idea().id()).orElseThrow().open(), "the book follows it all the same");

        assertEquals(entry.idea(), ideas(at(EVENING), store, markets, IdeaFacts.none(), sources()).refresh().buy().getFirst().idea());
    }

    private TradeIdeas wanting(IdeaPreferences preferences, IdeaMarkets markets, List<HeldPosition> depot) {
        TradeIdeas ideas = new TradeIdeas(new TradeIdeas.Parts(at(EVENING), store, markets, IdeaFacts.none(), IdeaPlanner.none(), IdeaFixtures.PATIENT, sources(), IdeaProducts.none(),
                () -> preferences, () -> depot, id -> id));
        ideas.refresh();
        return ideas;
    }

    /** Another choice in "Mein Handel" counts for the ideas of the last days too. */
    @Test void whatTheUserNoLongerWantsLeavesTheList() {
        IdeaPreferences all = IdeaPreferences.of(List.of("demo"));
        IdeaEntry entry = wanting(all, markets, List.of()).board().buy().getFirst();

        TradeIdeas longer = wanting(new IdeaPreferences(List.of("demo"), true, Set.of(Horizon.MONTHS), null, false), markets, List.of());
        assertTrue(longer.board().buy().isEmpty());
        assertEquals("In „Mein Handel“ ist eine andere Haltedauer gewählt", longer.absence(entry));

        IdeaFixtures.Markets american = new IdeaFixtures.Markets() {
            @Override public List<Market> choices() {
                return List.of(new Market("demo", "Demo-Index", "de"), new Market("demo-us", "Demo-US-Index", "us"));
            }
        };
        TradeIdeas elsewhere = wanting(IdeaPreferences.of(List.of("demo-us")), american, List.of());
        assertTrue(elsewhere.board().buy().isEmpty());
        assertEquals("In „Mein Handel“ ist ihr Markt nicht gewählt", elsewhere.absence(entry));

        TradeIdeas held = wanting(all, markets, List.of(new HeldPosition(A, "", d(10), 3.0, null, null, TODAY, true, "Übungskonto")));
        assertEquals("Du hältst die Aktie, siehe „Halten oder Verkaufen“", held.absence(entry));

        assertEquals(entry.idea().id(), wanting(all, markets, List.of()).board().buy().getFirst().idea().id(), "chosen again, it is there again");
    }

    @Test void anAdvisorsIdeaStaysWhateverHoldingTimeIsUsual() {
        IdeaPreferences days = new IdeaPreferences(List.of("demo"), true, Set.of(Horizon.DAYS), null, false);
        TradeIdeas ideas = wanting(days, markets, List.of());
        IdeaProposal sound = new IdeaProposal("handel", B, IdeaDirection.RISING, Horizon.MONTHS, d(95), d(112), List.of(reason(IdeaProposal.SOURCE, ReasonOrigin.CHART,
                "Hält die Unterstützung", 20), reason(IdeaProposal.SOURCE, ReasonOrigin.COMPANY, "Auftragsbestand gestiegen", 15)), List.of(), "Schluss unter 95 €");
        assertTrue(ideas.propose(sound).accepted());

        assertEquals(List.of("Demo B AG"), names(ideas));
        ideas.refresh();
        assertEquals(List.of("Demo B AG"), names(ideas), "the next run finds it as sound as before");
        assertEquals("handel", ideas.board().buy().getFirst().idea().author());

        ideas.choose(IdeaProposal.SOURCE, SourceChoice.OFF);
        ideas.refresh();
        assertEquals(List.of(), names(ideas));
        assertEquals("Vorschlag eines Beraters: Von dir abgeschaltet", ideas.absence(ideas.book().open(B).orElseThrow()));
        IdeaProposal another = new IdeaProposal("forschung", A, IdeaDirection.RISING, Horizon.WEEKS, d(95), d(112), sound.reasons(), List.of(), "");
        assertEquals("Vorschläge von Beratern zählen gerade nicht. Von dir abgeschaltet.", ideas.propose(another).refusal());
    }

    private static List<String> names(TradeIdeas ideas) {
        return names(ideas.board());
    }

    private static List<String> names(IdeaBoard board) {
        return board.buy().stream().map(entry -> entry.idea().security().name()).toList();
    }

    @Test void nothingSuggestsItselfIsAFullAnswer() {
        TradeIdeas ideas = ideas(at(EVENING), store, markets, IdeaFacts.none(), List.of(source("kurs", IdeaSource.Stage.WIDE, List.of())));

        IdeaBoard board = ideas.refresh();

        assertTrue(board.computed());
        assertTrue(board.buy().isEmpty());
        assertTrue(board.notes().isEmpty(), "nothing was missing: " + board.notes());
    }

    @Test void theLastBoardIsThereAfterARestart() {
        ideas(at(EVENING), store, markets, IdeaFacts.none(), sources()).refresh();

        TradeIdeas again = ideas(at(EVENING.plus(Duration.ofHours(8))), store, markets, IdeaFacts.none(), sources());

        assertEquals(1, again.board().buy().size());
        assertEquals(EVENING, again.board().computedAt());
    }

    @Test void anIdeaIsFollowedToItsEndAndCounted() {
        ideas(at(EVENING), store, markets, IdeaFacts.none(), sources()).refresh();
        List<DailyBar> later = new ArrayList<>(flat(TODAY, 80, 100));
        later.add(bar(MarketDays.plus("de", TODAY, 1), 101, 113, 100, 111));
        markets.with(A, later);
        markets.index = flat(MarketDays.plus("de", TODAY, 1), 60, 1000);

        TradeIdeas ideas = ideas(at(EVENING.plus(Duration.ofDays(1))), store, markets, IdeaFacts.none(), List.of());
        IdeaBoard board = ideas.refresh();

        IdeaEntry entry = ideas.book().entries().get(0);
        assertEquals(IdeaOutcome.State.TARGET, entry.outcome().state());
        assertTrue(board.buy().isEmpty(), "what has reached its target is no longer proposed");
        IdeaResults results = ideas.results();
        assertEquals(1, results.all().targets());
        assertEquals(11.5, results.source("kurs").orElseThrow().mean(), 1e-9);
        assertEquals(11.5, results.source("branche").orElseThrow().mean(), 1e-9, "every source that took part answers for it");
        assertEquals("Programm", results.author(TradeIdea.RULES).orElseThrow().name());
    }

    @Test void anIdeaPutAsideLeavesTheBoardButStaysInTheBook() {
        TradeIdeas ideas = ideas(at(EVENING), store, markets, IdeaFacts.none(), sources());
        String id = ideas.refresh().buy().get(0).idea().id();

        ideas.putAside(id, Dislike.NOT_NOW);
        assertTrue(ideas.board().buy().isEmpty());
        assertTrue(ideas.refresh().buy().isEmpty(), "it does not come back with the next run");
        assertTrue(ideas.book().entry(id).orElseThrow().hidden());

        ideas.showAgain(id);
        assertEquals(1, ideas.board().buy().size());
        assertFalse(ideas.book().entry(id).orElseThrow().hidden());
    }

    @Test void oneSourceThatFailsLeavesTheOthersWorking() {
        IdeaSource broken = new IdeaSource() {
            @Override public String id() {
                return "kaputt";
            }

            @Override public String name() {
                return "Insidergeschäfte";
            }

            @Override public String description() {
                return "";
            }

            @Override public Search begin(IdeaRun run) {
                return () -> {
                    throw new IllegalStateException("no network");
                };
            }
        };
        List<IdeaSource> all = new ArrayList<>(sources());
        all.add(0, broken);

        IdeaBoard board = ideas(at(EVENING), store, markets, IdeaFacts.none(), all).refresh();

        assertEquals(1, board.buy().size());
        assertEquals(List.of("„Insidergeschäfte“ konnte dieses Mal nicht ausgewertet werden."), board.notes());
    }

    @Test void aSourceThatKeepsLosingCountsLessAndTheUserCanDecideOtherwise() {
        // Closed ideas of the source: each lost money while the market stood still.
        for (int i = 0; i < 16; i++) {
            TradeIdea old = idea("old" + i, A, EVENING.minus(Duration.ofDays(60 + i)), TODAY.minusDays(60 + i), Horizon.DAYS);
            old = new TradeIdea(old.id(), old.security(), old.horizon(), old.createdAt(), old.session(), old.close(), old.levels(), old.summary(),
                    old.reasons(), old.objections(), old.lapses(), old.dates(), null, List.of("kurs"), TradeIdea.RULES, List.of(), List.of());
            assertTrue(store.add(IdeaEntry.open(old).with(new IdeaOutcome(IdeaOutcome.State.STOP, TODAY.minusDays(50 + i), d(95), -5, -5.5, 0.0, 3))));
        }
        TradeIdeas ideas = ideas(at(EVENING), store, markets, IdeaFacts.none(), sources());

        TradeIdeas.SourceInfo info = ideas.sources().get(0);
        assertEquals(0.5, info.weight().factor());
        assertEquals("Halbes Gewicht: im Mittel −5,5 % nach Kosten in 16 Ideen", info.weight().why());
        assertTrue(ideas.refresh().buy().isEmpty(), "with half the weight the reasons no longer suffice");

        ideas.choose("kurs", SourceChoice.FULL);
        assertEquals(1, ideas.sources().get(0).weight().factor());
        assertEquals(1, ideas.refresh().buy().size());

        ideas.choose("kurs", SourceChoice.AUTOMATIC);
        assertEquals(0.5, ideas.sources().get(0).weight().factor());
    }

    @Test void anAdvisorsProposalPassesTheSameChecks() {
        TradeIdeas ideas = ideas(at(EVENING), store, markets, IdeaFacts.none(), sources());
        IdeaProposal thin = new IdeaProposal("handel", B, IdeaDirection.RISING, Horizon.WEEKS, d(95), d(112),
                List.of(reason(IdeaProposal.SOURCE, ReasonOrigin.CHART, "Hält die Unterstützung", 20)), List.of(), "");
        IdeaProposal sound = new IdeaProposal("handel", B, IdeaDirection.RISING, Horizon.WEEKS, d(95), d(112),
                List.of(reason(IdeaProposal.SOURCE, ReasonOrigin.CHART, "Hält die Unterstützung", 20),
                        reason(IdeaProposal.SOURCE, ReasonOrigin.COMPANY, "Auftragsbestand gestiegen", 15)), List.of(), "Schluss unter 95 €");
        IdeaProposal greedy = new IdeaProposal("handel", B, IdeaDirection.RISING, Horizon.WEEKS, d(95), d(104), sound.reasons(), List.of(), "");

        assertEquals("Zu wenig spricht dafür: 22 von 40 nötigen Punkten.", ideas.propose(thin).refusal());
        assertTrue(ideas.propose(greedy).refusal().startsWith("Chance zu klein"), ideas.propose(greedy).refusal());

        TradeIdeas.Verdict verdict = ideas.propose(sound);
        assertTrue(verdict.accepted(), verdict.refusal());
        assertEquals("handel", verdict.entry().idea().author());
        assertEquals("Zu Demo B AG läuft schon eine Idee.", ideas.propose(sound).refusal());
        assertEquals("Berater handel", ideas.results().author("handel").orElseThrow().name());
    }

    @Test void positionsGetTheirAdviceAndTheHeldShareIsNoIdea() {
        HeldPosition mine = new HeldPosition(A, "", d(10), 3.0, null, null, TODAY, true, "Übungskonto");
        TradeIdeas ideas = new TradeIdeas(new TradeIdeas.Parts(at(EVENING), store, markets, IdeaFacts.none(), IdeaPlanner.none(), IdeaFixtures.PATIENT,
                sources(), IdeaProducts.none(), () -> IdeaPreferences.of(List.of("demo")), () -> List.of(mine), id -> id));

        IdeaBoard board = ideas.refresh();

        assertEquals(PositionAdvice.Action.LET_RUN, board.positions().get(0).action());
        assertTrue(board.buy().isEmpty());
        assertTrue(board.refused().stream().anyMatch(one -> one.rule().equals("Schon im Depot")));
    }

    // ---- what the sources say about what is held

    private static List<String> texts(List<IdeaReason> reasons) {
        return reasons.stream().map(IdeaReason::text).toList();
    }

    private TradeIdeas holding(HeldPosition position, List<IdeaSource> sources) {
        return new TradeIdeas(new TradeIdeas.Parts(at(EVENING), store, markets, IdeaFacts.none(), IdeaPlanner.none(), IdeaFixtures.PATIENT, sources,
                IdeaProducts.none(), () -> IdeaPreferences.of(List.of("demo")), () -> List.of(position), id -> id));
    }

    private static List<IdeaSource> heard(IdeaSecurity security) {
        Candidate bad = Candidate.support("nachrichten", security, IdeaDirection.RISING)
                .but(reason("nachrichten", ReasonOrigin.NEWS, "Schlechte Nachricht", 13)).build();
        return List.of(source("branche", IdeaSource.Stage.WIDE, List.of(support("branche", security, ReasonOrigin.SECTOR, 12))),
                source("nachrichten", IdeaSource.Stage.NARROW, List.of(bad)));
    }

    @Test void theSourcesSpeakAboutWhatIsHeldToo() {
        IdeaSecurity elsewhere = share("Z", "Handel");
        markets.bars.put(elsewhere.key(), flat(TODAY, 80, 50));
        HeldPosition mine = new HeldPosition(elsewhere, "", d(10), 3.0, null, null, TODAY, false, "");

        PositionAdvice advice = holding(mine, heard(elsewhere)).refresh().positions().getFirst();

        assertEquals("Der Trend trägt.", advice.sentence(), "the rules decide by the price as before");
        assertEquals(List.of("Stütze aus branche"), texts(advice.reasons()));
        assertEquals(List.of("Schlechte Nachricht"), texts(advice.objections()));
        assertEquals("Schlechte Nachricht", advice.warning().orElseThrow().text(), "bad news is worth a look before the price falls");
    }

    @Test void whatWasSaidStaysUntilTheSourcesAreAskedAgain() {
        HeldPosition mine = new HeldPosition(A, "", d(10), 3.0, null, null, TODAY, false, "");
        TradeIdeas ideas = holding(mine, heard(A));
        ideas.refresh();
        assertEquals(List.of("Schlechte Nachricht"), texts(ideas.refreshPositions().positions().getFirst().objections()));

        assertEquals(List.of("Schlechte Nachricht"), texts(holding(mine, heard(A)).refreshPositions().positions().getFirst().objections()), "also after a restart");
        assertEquals(List.of(), holding(mine, List.of()).refresh().positions().getFirst().objections(), "a source that is gone says nothing");
    }

    @Test void whoGainsFromFallingPricesHearsItTheOtherWayRound() {
        HeldProduct put = new HeldProduct(false, "der Schein", TODAY.plusDays(90), 90L, 0.4, -5.0, 3.0, null, false, "");
        HeldPosition mine = new HeldPosition(A, "Demo-Put auf A", d(100), 3.0, null, null, TODAY, false, "", put, null);

        PositionAdvice advice = holding(mine, heard(A)).refresh().positions().getFirst();

        assertEquals(List.of("Schlechte Nachricht"), texts(advice.reasons()));
        assertEquals(List.of("Stütze aus branche"), texts(advice.objections()));
    }

    @Test void whatWasBoughtIsNothingToBuyAnyMore() {
        List<HeldPosition> depot = new ArrayList<>();
        TradeIdeas ideas = new TradeIdeas(new TradeIdeas.Parts(at(EVENING), store, markets, IdeaFacts.none(), IdeaPlanner.none(), IdeaFixtures.PATIENT,
                sources(), IdeaProducts.none(), () -> IdeaPreferences.of(List.of("demo")), () -> List.copyOf(depot), id -> id));
        String id = ideas.refresh().buy().get(0).idea().id();

        depot.add(new HeldPosition(A, "Demo-Call auf A", d(100), 0.0, null, null, TODAY, true, "Übungskonto"));
        assertTrue(ideas.refreshPositions().buy().isEmpty(), "at once, without a full run");
        assertTrue(ideas.refresh().buy().isEmpty());
        assertTrue(ideas.book().entry(id).orElseThrow().open(), "the book still follows it");
        ideas.putAside(id, Dislike.NOT_NOW);
        ideas.showAgain(id);
        assertTrue(ideas.board().buy().isEmpty());

        depot.clear();
        ideas.refreshPositions();
        assertEquals(id, ideas.refresh().buy().get(0).idea().id(), "sold again, and the idea still stands");
    }

    @Test void whatTheUserDecidesInTheMiddleOfItCounts() {
        Runnable nothing = () -> { };
        AtomicReference<Runnable> whileLookingAtPositions = new AtomicReference<>(nothing), whileChoosing = new AtomicReference<>(nothing);
        IdeaFacts facts = new IdeaFacts() {
            /** Asked about the other share, when it is settled already which ideas of the book stay. */
            @Override public Dates dates(IdeaSecurity security, LocalDate from, LocalDate to) {
                whileChoosing.get().run();
                return Dates.none();
            }
        };
        TradeIdeas ideas = new TradeIdeas(new TradeIdeas.Parts(at(EVENING), store, markets, facts, IdeaPlanner.none(), IdeaFixtures.PATIENT, sources(),
                IdeaProducts.none(), () -> IdeaPreferences.of(List.of("demo")), () -> {
            whileLookingAtPositions.get().run();
            return List.of();
        }, id -> id));
        String id = ideas.refresh().buy().get(0).idea().id();

        whileLookingAtPositions.set(() -> ideas.putAside(id, Dislike.NOT_NOW));
        assertTrue(ideas.refreshPositions().buy().isEmpty(), "put aside while the positions were looked at");
        whileLookingAtPositions.set(nothing);
        ideas.showAgain(id);

        whileChoosing.set(() -> ideas.putAside(id, Dislike.NOT_NOW));
        assertTrue(ideas.refresh().buy().isEmpty(), "put aside while the ideas were worked out");
        whileChoosing.set(() -> ideas.showAgain(id));
        assertEquals(List.of(id), ideas.refresh().buy().stream().map(entry -> entry.idea().id()).toList(), "brought back while the ideas were worked out");
    }

    @Test void theBookKeepsTheUsersWordWhileItFollowsThePrices() {
        String id = ideas(at(EVENING), store, markets, IdeaFacts.none(), sources()).refresh().buy().get(0).idea().id();
        List<DailyBar> later = new ArrayList<>(flat(TODAY, 80, 100));
        later.add(bar(MarketDays.plus("de", TODAY, 1), 101, 104, 100, 103));
        IdeaBook book = new IdeaBook(store, at(EVENING.plus(Duration.ofDays(1))));

        book.follow(new IdeaFixtures.Markets() {
            @Override public Optional<Bars> bars(IdeaSecurity security) {
                book.putAside(id, Dislike.NOT_NOW);
                return super.bars(security);
            }
        }.with(A, later), IdeaFacts.none());

        IdeaEntry entry = book.entry(id).orElseThrow();
        assertTrue(entry.hidden());
        assertEquals(1, entry.outcome().sessions());
    }

    @Test void progressAndResultReachTheListeners() {
        TradeIdeas ideas = ideas(at(EVENING), store, markets, IdeaFacts.none(), sources());
        AtomicInteger running = new AtomicInteger(), calls = new AtomicInteger();
        Runnable stop = ideas.listen(() -> {
            calls.incrementAndGet();
            if (ideas.progress().running()) running.incrementAndGet();
        });

        ideas.refresh();
        assertTrue(running.get() > 0);
        assertFalse(ideas.progress().running());
        int heard = calls.get();
        stop.run();
        ideas.refresh();
        assertEquals(heard, calls.get());
    }

    @Test void missingPricesAreSaidInPlainWords() {
        IdeaBoard none = ideas(at(EVENING), store, new IdeaFixtures.Markets(), IdeaFacts.none(), sources()).refresh();
        assertEquals(List.of("Für die gewählten Märkte sind noch keine Aktien bekannt."), none.notes());

        IdeaFixtures.Markets bare = new IdeaFixtures.Markets().with(A, List.of()).with(B, List.of());
        IdeaBoard empty = ideas(at(EVENING), new InMemoryIdeaStore(), bare, IdeaFacts.none(), sources()).refresh();
        assertTrue(empty.notes().get(0).startsWith("Zu den gewählten Märkten liegen noch keine Tageskurse vor."), empty.notes().toString());
    }

    @Test void theRunningDayIsNeverTakenForAFinishedOne() {
        Instant noon = Instant.parse("2026-03-10T11:00:00Z");
        IdeaStock stock = IdeaStock.of(A, flat(TODAY, 80, 100), true, noon);

        assertEquals(79, stock.size());
        assertEquals(TODAY, stock.priceDay().orElseThrow());
        assertTrue(stock.running().isPresent());
        assertEquals(80, IdeaStock.of(A, flat(TODAY, 80, 100), true, EVENING).size());
    }
}
