package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.school.Schooling;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.WindowHelp;
import demo.ui.fx.shell.PerspectiveView;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import javafx.scene.Node;
import javafx.scene.control.Button;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * "Nachschlagen": the calculators, every technical term and what each window is there for, in one list with one
 * search. An entry is known by a key: {@code begriff:Omega}, {@code fenster:warrants}, {@code rechner:hebel}.
 */
final class LookUpPage extends ShelfPage {
    private static final String TERM = "begriff:", WINDOW = "fenster:", CALCULATOR = "rechner:";

    private final Schooling schooling;

    LookUpPage(School school, Schooling schooling) {
        super(school, "lookUp", "Begriff, Fenster oder Rechner", new EmptyState(Icons.BOOK, "Dazu steht hier nichts."), school.entry());
        this.schooling = schooling;
        start();
    }

    static String key(GlossaryTerm term) {
        return TERM + term.term();
    }

    static String key(PanelKind kind) {
        return WINDOW + kind.id();
    }

    static String key(Calculators.Kind calculator) {
        return CALCULATOR + calculator.id;
    }

    @Override List<EntryList.Row> rows(String typed) {
        List<EntryList.Row> rows = new ArrayList<>();
        List<Calculators.Kind> calculators = Calculators.Kind.find(typed);
        List<PanelKind> windows = windows(typed);
        if (typed.isEmpty()) {
            section(rows, "Rechner", calculators.stream().map(LookUpPage::entry).toList());
            // The glossary is long: its first letters are the headings.
            String letter = "";
            for (GlossaryTerm term : schooling.library().terms()) {
                String first = initial(term.term());
                if (!first.equals(letter)) rows.add(new EntryList.Section(first));
                letter = first;
                rows.add(entry(term));
            }
            section(rows, "Fenster", windows.stream().map(LookUpPage::entry).toList());
            return rows;
        }
        section(rows, "Begriffe", schooling.search().terms(typed).stream().map(LookUpPage::entry).toList());
        section(rows, "Rechner", calculators.stream().map(LookUpPage::entry).toList());
        section(rows, "Fenster", windows.stream().map(LookUpPage::entry).toList());
        return rows;
    }

    private static void section(List<EntryList.Row> rows, String title, List<EntryList.Entry> entries) {
        if (entries.isEmpty()) return;
        rows.add(new EntryList.Section(title));
        rows.addAll(entries);
    }

    private static EntryList.Entry entry(GlossaryTerm term) {
        return new EntryList.Entry(key(term), term.term(), null);
    }

    private static EntryList.Entry entry(Calculators.Kind calculator) {
        return new EntryList.Entry(key(calculator), calculator.title, Icons.CALCULATOR);
    }

    private static EntryList.Entry entry(PanelKind kind) {
        return new EntryList.Entry(key(kind), kind.label(), PerspectiveView.icon(kind));
    }

    private static String initial(String term) {
        String first = term.substring(0, 1).toUpperCase(Locale.GERMAN);
        String plain = java.text.Normalizer.normalize(first, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return Character.isLetter(plain.charAt(0)) ? plain : "0–9";
    }

    /** The windows the program has and the school explains, by name. */
    private List<PanelKind> windows(String typed) {
        String wanted = typed.toLowerCase(Locale.GERMAN);
        List<PanelKind> found = new ArrayList<>();
        for (WindowHelp help : schooling.library().windows()) {
            Optional<PanelKind> kind = kind(help.window());
            if (kind.isPresent() && kind.get().label().toLowerCase(Locale.GERMAN).contains(wanted)) found.add(kind.get());
        }
        found.sort(java.util.Comparator.comparing(PanelKind::label, java.text.Collator.getInstance(Locale.GERMAN)));
        return found;
    }

    private static Optional<PanelKind> kind(String id) {
        for (PanelKind kind : PanelKind.values()) if (kind.id().equalsIgnoreCase(id)) return Optional.of(kind);
        return Optional.empty();
    }

    @Override Node page(String key) {
        if (key.startsWith(TERM)) {
            Optional<GlossaryTerm> term = schooling.library().term(key.substring(TERM.length()));
            if (term.isPresent()) return term(term.get());
        }
        if (key.startsWith(WINDOW)) {
            Optional<PanelKind> kind = kind(key.substring(WINDOW.length()));
            if (kind.isPresent()) return window(kind.get());
        }
        if (key.startsWith(CALCULATOR)) {
            for (Calculators.Kind calculator : Calculators.Kind.values()) {
                if (key.endsWith(":" + calculator.id)) return Calculators.page(calculator, school);
            }
        }
        return null;
    }

    @Override String name(String key) {
        String name = key.substring(key.indexOf(':') + 1);
        if (key.startsWith(WINDOW)) return kind(name).map(PanelKind::label).orElse(name);
        for (Calculators.Kind calculator : Calculators.Kind.values()) if (key(calculator).equals(key)) return calculator.title;
        return name;
    }

    private Node term(GlossaryTerm term) {
        Article page = new Article().title(term.term());
        if (!term.also().isEmpty()) page.note("auch: " + String.join(", ", term.also()));
        page.text(term.brief()).box("Beispiel", term.example()).box("Darauf achten", term.watch());
        if (!term.evidence().isEmpty()) page.add(new MeasuredBox(school.context().research(), term.term(), term.evidence()));
        List<Node> actions = new ArrayList<>();
        if (term.show() != null) {
            Button show = Article.button(new Article.Link("Im Programm zeigen", Icons.EYE, () -> school.player().get().term(term)));
            show.disableProperty().bind(school.player().isNull());
            actions.add(show);
        }
        lesson(term.lesson()).ifPresent(actions::add);
        if (!actions.isEmpty()) page.actions(actions.toArray(Node[]::new));
        page.links("Gehört dazu", terms(term.related()));
        return page.sources(term.sources(), term.asOf());
    }

    private Node window(PanelKind kind) {
        Article page = new Article().title(kind.label());
        Optional<WindowHelp> help = schooling.library().window(kind.id());
        page.text(help.map(WindowHelp::purpose).orElse("Zu diesem Fenster steht hier noch nichts."));
        page.links("Wie mache ich …?", schooling.library().howTosFor(kind.id()).stream()
                .map(howTo -> new Article.Link(howTo.question(), Icons.ARROW_RIGHT, () -> school.showHowTo(howTo.id()))).toList());
        help.flatMap(known -> lesson(known.lesson())).ifPresent(page::actions);
        help.ifPresent(known -> page.links("Begriffe in diesem Fenster", terms(known.terms())));
        return page;
    }

    private List<Article.Link> terms(List<String> names) {
        List<Article.Link> links = new ArrayList<>();
        for (String name : names) {
            schooling.library().term(name).ifPresent(term -> links.add(new Article.Link(term.term(), null, () -> school.showTerm(term.term()))));
        }
        return links;
    }

    private Optional<Node> lesson(String id) {
        return schooling.library().lesson(id).map(lesson -> Article.button(new Article.Link("Lektion: " + lesson.title(), Icons.SCHOOL,
                () -> school.showLesson(lesson.id()))));
    }
}
