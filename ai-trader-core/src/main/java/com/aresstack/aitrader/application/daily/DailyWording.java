package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.BackgroundTask;
import com.aresstack.aitrader.domain.briefing.daily.DailyAuthor;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyPart;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.DailySentence;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Has the advisors put a report into words with one question. The program checks every sentence against its own
 * statements; a part of which too little is left stands as the program wrote it.
 */
final class DailyWording {
    static final String NOBODY = "Es ist kein Sprachmodell eingerichtet.";
    /** Two minutes read aloud, with a little room for what the program adds. */
    private static final int MOST_WORDS = 295;

    /** @param parts the finished text; the program's own when nobody could be asked */
    record Worded(List<DailyPart> parts, DailyAuthor author) {
    }

    private final BackgroundModel model;
    private final Function<String, Set<String>> countriesNamed;

    /** @param model null when the program has none */
    DailyWording(BackgroundModel model, Function<String, Set<String>> countriesNamed) {
        this.model = model;
        this.countriesNamed = countriesNamed;
    }

    /**
     * @param task      the question about this draft, see {@link DailyPrompt#task}
     * @param strangers names the program knows; one that no statement names must not turn up
     */
    Worded word(DailyDraft draft, BackgroundTask task, LocalDate today, Collection<String> strangers) {
        if (model == null) return new Worded(draft.parts(), DailyAuthor.program(NOBODY));
        List<DailyFact> facts = draft.shareable();
        BackgroundModel.Answer answer;
        try {
            answer = model.ask(task);
        } catch (RuntimeException refused) {
            return new Worded(draft.parts(), DailyAuthor.program(reason(refused)));
        }
        List<String> unknown = new ArrayList<>(strangers);
        unknown.addAll(DatePart.FIGURES);
        SentenceCheck check = new SentenceCheck(facts, unknown, today, countriesNamed);
        Map<DailySection, String> written = DailyPrompt.parts(answer.text());
        List<DailyPart> parts = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        for (DailyPart own : draft.parts()) {
            String text = written.get(own.section());
            SentenceCheck.Result result = text == null ? new SentenceCheck.Result(List.of(), List.of()) : check.part(text);
            result.dropped().forEach(sentence -> dropped.add(own.section().title(draft.kind(), today, draft.points()) + ": " + sentence));
            // Where more had to go than could stay, the rest no longer makes sense either.
            boolean good = !result.kept().isEmpty() && result.kept().size() >= result.dropped().size();
            parts.add(good ? new DailyPart(own.section(), completed(draft, own.section(), result.kept()), true) : own);
        }
        String note = parts.stream().anyMatch(DailyPart::worded) ? "" : written.isEmpty() ? "Die Antwort des Sprachmodells hatte nicht die verlangte Form."
                : "Was das Sprachmodell geschrieben hat, war nicht durch die Daten gedeckt.";
        return new Worded(shortened(draft, parts), new DailyAuthor(answer.model(), answer.cents(), !answer.estimated(), dropped, note));
    }

    private static String reason(RuntimeException failure) {
        return failure.getMessage() == null || failure.getMessage().isBlank() ? "Das Sprachmodell hat nicht geantwortet." : failure.getMessage().strip();
    }

    /** Adds what the model must not or did not say: the user's own amounts, and every warrant in the depot. */
    private static List<DailySentence> completed(DailyDraft draft, DailySection section, List<DailySentence> kept) {
        Set<String> told = new HashSet<>();
        kept.forEach(sentence -> told.addAll(sentence.facts()));
        List<DailySentence> before = new ArrayList<>();
        List<DailySentence> after = new ArrayList<>();
        for (DailyDraft.Must must : draft.musts()) {
            if (must.section() == section) (draft.secret(must.own()) ? before : after).addAll(must.missing(told));
        }
        before.addAll(kept);
        before.addAll(after);
        return before;
    }

    /** Takes the last sentence of the longest worded part until the report has its length; what must stay stays. */
    private static List<DailyPart> shortened(DailyDraft draft, List<DailyPart> parts) {
        Set<String> needed = new HashSet<>();
        draft.musts().forEach(must -> must.sentences().forEach(sentence -> needed.addAll(sentence.facts())));
        List<DailyPart> result = new ArrayList<>(parts);
        while (result.stream().mapToInt(DailyWording::words).sum() > MOST_WORDS) {
            int longest = -1;
            for (int i = 0; i < result.size(); i++) {
                DailyPart part = result.get(i);
                if (!part.worded() || part.sentences().size() < 3 || part.sentences().getLast().facts().stream().anyMatch(needed::contains)) continue;
                if (longest < 0 || words(part) > words(result.get(longest))) longest = i;
            }
            if (longest < 0) break;
            DailyPart part = result.get(longest);
            result.set(longest, new DailyPart(part.section(), part.sentences().subList(0, part.sentences().size() - 1), true));
        }
        return List.copyOf(result);
    }

    private static int words(DailyPart part) {
        return part.text().split("\\s+").length;
    }
}
