package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.school.SchoolLibrary;
import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.search.ProgramSearch;

import java.util.List;

/** What the school offers to the search in the title bar: the instructions, the lessons and the terms of the glossary. */
final class SchoolEntries {
    private SchoolEntries() {
    }

    static void register(ProgramSearch search, SchoolDesk school, SchoolLibrary library) {
        List<ProgramEntry> howTos = library.howTos().stream().map(howTo -> new ProgramEntry("Anleitung", howTo.question(),
                howTo.answer().split("\n", 2)[0], howTo.also(), () -> school.showHowTo(howTo.id()))).toList();
        List<ProgramEntry> lessons = library.lessons().stream().map(lesson -> new ProgramEntry("Lektion", lesson.title(),
                lesson.opening(), List.of(), () -> school.start(lesson.id()))).toList();
        List<ProgramEntry> terms = library.terms().stream().map(term -> new ProgramEntry("Begriff", term.term(),
                term.brief(), term.also(), () -> school.showTerm(term.term()))).toList();
        search.register("instructions", 500, () -> howTos);
        search.register("lessons", 600, () -> lessons);
        search.register("terms", 700, () -> terms);
    }
}
