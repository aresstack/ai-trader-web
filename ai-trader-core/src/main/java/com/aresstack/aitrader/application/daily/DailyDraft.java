package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPart;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.DailySentence;
import com.aresstack.aitrader.domain.briefing.daily.WatchOutcome;
import com.aresstack.aitrader.domain.briefing.daily.WatchPoint;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * A report made of data alone: every statement with its number, and the text the program itself says. It is a
 * finished report as it stands; the advisors may put it into better words but add nothing to it.
 *
 * @param facts    every statement, numbered by part, e.g. "M1" for the first about the markets
 * @param parts    the program's own text
 * @param points   what it says to keep an eye on
 * @param outcomes what became of the points earlier reports named
 * @param musts    what the report says in any case, whoever words it
 */
public record DailyDraft(DailyKind kind, List<DailyFact> facts, List<DailyPart> parts, List<WatchPoint> points, List<WatchOutcome> outcomes,
                         List<Must> musts) {
    /**
     * Sentences that belong together and must not be missing, e.g. how a warrant in the depot stands.
     *
     * @param own id of the statement they are there for
     */
    public record Must(DailySection section, List<DailySentence> sentences, String own) {
        /** What a text that rests on these statements still has to say; empty when it told the matter itself. */
        List<DailySentence> missing(Collection<String> told) {
            if (told.contains(own)) return List.of();
            int from = 0;
            // The move of the underlying may have been told already; the warrant itself has not.
            for (int i = 0; i < sentences.size(); i++) if (sentences.get(i).facts().equals(List.of(own))) from = i;
            boolean begun = sentences.subList(0, from).stream().anyMatch(sentence -> told.containsAll(sentence.facts()));
            return begun ? sentences.subList(from, sentences.size()) : sentences;
        }
    }

    /** Statements of one part a language model gets; the rest is evidence the reader can look up. */
    private static final int MOST_PER_PART = 16;
    /** Two minutes read aloud. Whatever goes beyond is left to the evidence. */
    private static final int MOST_WORDS = 290;

    /**
     * @param due     points earlier reports named for today
     * @param settled outcomes the reports of this week already found
     */
    public static DailyDraft of(DailyInputs in, List<WatchPoint> due, List<WatchOutcome> settled, HeadlinePlaces places, WorldCountries countries) {
        List<PartDraft> drafts = new ArrayList<>();
        drafts.add(MarketPart.of(in));
        drafts.add(ValuePart.of(in));
        drafts.add(WorldPart.of(in, countries));
        List<WatchOutcome> outcomes = List.of();
        if (in.kind() == DailyKind.EVENING || in.kind() == DailyKind.WEEK) {
            ReviewPart.Review review = ReviewPart.of(in, due, settled, places);
            drafts.add(review.draft());
            outcomes = review.outcomes();
        }
        drafts.add(DatePart.of(in, places));
        WatchPart.Outlook outlook = WatchPart.of(in, places);
        drafts.add(outlook.draft());

        Map<DailyFact, String> ids = new IdentityHashMap<>();
        List<DailyFact> facts = new ArrayList<>();
        for (PartDraft draft : drafts) {
            int number = 1;
            for (DailyFact fact : draft.facts()) {
                String id = letter(draft.section()) + number++;
                ids.put(fact, id);
                facts.add(fact.withId(id));
            }
        }
        shorten(drafts);
        List<DailyPart> parts = new ArrayList<>();
        List<Must> musts = new ArrayList<>();
        for (PartDraft draft : drafts) {
            List<DailySentence> sentences = new ArrayList<>();
            for (PartDraft.Line line : draft.lines()) {
                // A line of several sentences keeps its evidence sentence by sentence.
                List<String> behind = line.facts().stream().map(ids::get).toList();
                List<DailySentence> cut = ReportSentences.of(line.text()).stream().map(sentence -> new DailySentence(sentence, evidence(sentence, line.facts(), ids, behind))).toList();
                sentences.addAll(cut);
                if (line.must()) musts.add(new Must(draft.section(), cut, ids.get(line.own())));
            }
            if (!sentences.isEmpty()) parts.add(new DailyPart(draft.section(), sentences, false));
        }
        return new DailyDraft(in.kind(), List.copyOf(facts), List.copyOf(parts), outlook.points(), outcomes, List.copyOf(musts));
    }

    /** Drops the least important line of the longest part until the report can be read aloud in two minutes; every part keeps two. */
    private static void shorten(List<PartDraft> drafts) {
        while (drafts.stream().mapToInt(DailyDraft::words).sum() > MOST_WORDS) {
            PartDraft longest = drafts.stream().filter(draft -> draft.lines().size() > 2 || draft.section() == DailySection.WORLD && draft.lines().size() > 1)
                    .filter(draft -> lightest(draft) >= 0).max(Comparator.comparingInt(DailyDraft::words)).orElse(null);
            if (longest == null) return;
            longest.lines().remove(lightest(longest));
        }
    }

    /** The line that can go first; -1 when all have to stay. Dates are read by the clock, everything else by its weight. */
    private static int lightest(PartDraft draft) {
        int found = -1;
        for (int i = draft.lines().size() - 1; i >= 0; i--) {
            PartDraft.Line line = draft.lines().get(i);
            if (line.must() || line.facts().isEmpty()) continue;
            if (draft.section() != DailySection.DATES) return i == draft.lines().size() - 1 ? i : -1;
            if (found < 0 || line.facts().getFirst().weight() < draft.lines().get(found).facts().getFirst().weight()) found = i;
        }
        return found;
    }

    private static int words(PartDraft draft) {
        return draft.lines().stream().mapToInt(line -> line.text().split("\\s+").length).sum();
    }

    /** The statements a sentence was taken from literally; all of the line when it was put together from them. */
    private static List<String> evidence(String sentence, List<DailyFact> facts, Map<DailyFact, String> ids, List<String> all) {
        List<String> own = facts.stream().filter(fact -> fact.statement().contains(sentence)).map(ids::get).toList();
        return own.isEmpty() ? all : own;
    }

    private static String letter(DailySection section) {
        return switch (section) {
            case MARKETS -> "M";
            case MINE -> "W";
            case WORLD -> "P";
            case REVIEW -> "R";
            case DATES -> "T";
            case WATCH -> "A";
        };
    }

    /** What an outside model may see: nothing secret, and of every part only the heaviest statements. */
    public List<DailyFact> shareable() {
        List<DailyFact> shared = new ArrayList<>();
        for (DailySection section : DailySection.values()) {
            facts.stream().filter(fact -> fact.section() == section && !fact.secret()).limit(MOST_PER_PART).forEach(shared::add);
        }
        return shared;
    }

    /** Whether a statement is one an outside model never gets. */
    boolean secret(String factId) {
        return facts.stream().anyMatch(fact -> fact.secret() && fact.id().equals(factId));
    }

    public List<DailySection> sections() {
        return parts.stream().map(DailyPart::section).toList();
    }

    public DailyPart part(DailySection section) {
        return parts.stream().filter(part -> part.section() == section).findFirst().orElse(null);
    }
}
