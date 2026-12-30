package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.school.Schooling;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.school.HowTo;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import javafx.scene.Node;
import javafx.scene.control.Button;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** "Wie mache ich …?": a typed question, the instruction that answers it, and the advisor who shows it. */
final class HowToPage extends ShelfPage {
    private final Schooling schooling;

    HowToPage(School school, Schooling schooling) {
        super(school, "howTo", "Was möchtest du tun?", new EmptyState(Icons.SEARCH, "Dazu gibt es noch keine Anleitung."), school.howTo());
        this.schooling = schooling;
        start();
    }

    @Override List<EntryList.Row> rows(String typed) {
        List<HowTo> found = schooling.search().howTos(typed);
        if (!typed.isEmpty()) return new ArrayList<>(found.stream().map(HowToPage::entry).toList());
        // Without a question they stand in the order of the windows they are about.
        Map<String, List<HowTo>> byWindow = new LinkedHashMap<>();
        for (HowTo howTo : found) byWindow.computeIfAbsent(howTo.window(), window -> new ArrayList<>()).add(howTo);
        List<EntryList.Row> rows = new ArrayList<>();
        byWindow.forEach((window, howTos) -> {
            rows.add(new EntryList.Section(label(window)));
            howTos.forEach(howTo -> rows.add(entry(howTo)));
        });
        return rows;
    }

    private static EntryList.Entry entry(HowTo howTo) {
        return new EntryList.Entry(howTo.id(), howTo.question(), null);
    }

    private static String label(String window) {
        for (PanelKind kind : PanelKind.values()) if (kind.id().equalsIgnoreCase(window)) return kind.label();
        return "Im ganzen Programm";
    }

    @Override String name(String key) {
        return schooling.library().howTo(key).map(HowTo::question).orElse("");
    }

    @Override Node page(String key) {
        HowTo howTo = schooling.library().howTo(key).orElse(null);
        if (howTo == null) return null;
        Article page = new Article().title(howTo.question()).steps(howTo.answer());
        List<Node> actions = new ArrayList<>();
        if (!howTo.steps().isEmpty()) {
            Button show = Article.primary("Zeig es mir", Icons.PLAY, () -> school.player().get().howTo(howTo));
            show.disableProperty().bind(school.player().isNull());
            actions.add(show);
        }
        schooling.library().lesson(howTo.lesson()).ifPresent(lesson -> actions.add(Article.button(
                new Article.Link("Lektion: " + lesson.title(), Icons.SCHOOL, () -> school.showLesson(lesson.id())))));
        if (!actions.isEmpty()) page.actions(actions.toArray(Node[]::new));
        return page;
    }
}
