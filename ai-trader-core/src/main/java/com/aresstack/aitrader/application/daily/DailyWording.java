package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyAuthor;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyPart;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.DailySentence;

import java.time.Instant;
import java.time.ZoneId;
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
    /** Two minutes read aloud, with a little room for what the program adds. */
    private static final int MOST_WORDS = 340;

    /** @param parts the finished text; the program's own when nobody could be asked */
    record Worded(List<DailyPart> parts, DailyAuthor author) {
    }

    private final DailyModel model;
    private final Function<String, Set<String>> countriesNamed;

    DailyWording(DailyModel model, Function<String, Set<String>> countriesNamed) {
        this.model = model;
        this.countriesNamed = countriesNamed;
    }

    /** @param strangers names the program knows; one that no statement names must not turn up */
    Worded word(DailyDraft draft, Instant now, ZoneId zone, Collection<String> strangers) {
        List<DailyFact> facts = draft.shareable();
        String role = DailyPrompt.role(draft.kind(), draft.sections());
        String material = DailyPrompt.material(draft.kind(), now, zone, draft.sections(), facts);
        DailyModel.Answer answer;
        try {
            answer = model.write(role, material, DailyPrompt.ANSWER_TOKENS);
        } catch (DailyModel.Unanswered unanswered) {
            return new Worded(draft.parts(), new DailyAuthor("", unanswered.cents(), false, List.of(), reason(unanswered)));
        } catch (RuntimeException failed) {
            return new Worded(draft.parts(), DailyAuthor.program(reason(failed)));
        }
        SentenceCheck check = new SentenceCheck(facts, strangers, now.atZone(zone).toLocalDate(), countriesNamed);
        Map<DailySection, String> written = DailyPrompt.parts(answer.text());
        List<DailyPart> parts = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        for (DailyPart own : draft.parts()) {
            String text = written.get(own.section());
            SentenceCheck.Result result = text == null ? new SentenceCheck.Result(List.of(), List.of()) : check.part(text);
            result.dropped().forEach(sentence -> dropped.add(own.section().title(draft.kind()) + ": " + sentence));
            // Where more had to go than could stay, the rest no longer makes sense either.
            boolean good = !result.kept().isEmpty() && result.kept().size() >= result.dropped().size();
            parts.add(good ? new DailyPart(own.section(), completed(draft, own.section(), result.kept()), true) : own);
        }
        String note = parts.stream().anyMatch(DailyPart::worded) ? "" : written.isEmpty() ? "Die Antwort des Sprachmodells hatte nicht die verlangte Form."
                : "Was das Sprachmodell geschrieben hat, war nicht durch die Daten gedeckt.";
        return new Worded(shortened(draft, parts), new DailyAuthor(answer.model(), answer.cents(), answer.exact(), dropped, note));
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
