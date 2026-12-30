package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.school.Refresher;
import com.aresstack.aitrader.application.school.Schooling;
import com.aresstack.aitrader.domain.school.Course;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;
import com.aresstack.aitrader.domain.school.PathQuestion;
import demo.ui.fx.assistant.AdvisorPortrait;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.whiteboard.SvgPicture;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * "Lernen": on top the lesson to go on with, or the few questions that are due; below it the courses in the order that
 * suits the user, each with its lessons. A click on a lesson opens it for reading, its arrow starts it.
 */
final class LearnPage extends StackPane implements AutoCloseable {
    /** The course list's entry for the exercises on old prices. */
    static final String REPLAY = "zeitreise";
    private static final double COURSES = 236;

    private final School school;
    private final Schooling schooling;
    private final FxWorkspace workspace;
    private final StackPane head = new StackPane();
    private final ListView<String> courses = new ListView<>();
    private final ScrollPane scroll = new ScrollPane();
    private final BorderPane pages = new BorderPane();
    private final Random order = new Random();
    private final ChangeListener<String> turning = (observable, before, now) -> show();
    private final AtomicBoolean changed = new AtomicBoolean();
    private final com.aresstack.aitrader.application.port.Subscription following;
    /** Questions are being asked in the head; it stays until the user is through. */
    private boolean asking;
    private boolean showing;
    private SchoolReplay.View replay;

    LearnPage(School school, Schooling schooling, FxWorkspace workspace) {
        this.school = school;
        this.schooling = schooling;
        this.workspace = workspace;
        getStyleClass().add("learn");
        head.getStyleClass().add("learn-head");
        courses.getStyleClass().add("courses");
        courses.setAccessibleText("Kurse");
        courses.setCellFactory(view -> new CourseCell());
        courses.setMinWidth(150);
        courses.setPrefWidth(COURSES);
        courses.getSelectionModel().selectedItemProperty().addListener((observable, before, id) -> {
            if (showing || id == null) return;
            school.lesson().set("");
            school.course().set(id);
        });
        // A click on the course that lies open leads back from a lesson to its list.
        courses.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && !school.lesson().get().isEmpty()) school.lesson().set("");
        });
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("page-scroll");
        pages.setTop(head);
        pages.setLeft(courses);
        pages.setCenter(scroll);
        getChildren().add(pages);
        school.course().addListener(turning);
        school.lesson().addListener(turning);
        following = schooling.listen(() -> {
            if (changed.compareAndSet(false, true)) Platform.runLater(() -> {
                changed.set(false);
                refresh();
            });
        });
        refresh();
    }

    @Override public void close() {
        school.course().removeListener(turning);
        school.lesson().removeListener(turning);
        following.close();
        closeReplay();
    }

    private void refresh() {
        head();
        showing = true;
        try {
            List<String> ids = new ArrayList<>(schooling.courses().stream().map(Course::id).toList());
            if (school.replay().isPresent()) ids.add(REPLAY);
            if (!courses.getItems().equals(ids)) courses.getItems().setAll(ids);
            else courses.refresh();
        } finally {
            showing = false;
        }
        show();
    }

    // ── The head: what to do next ──────────────────────────────

    private void head() {
        if (asking) return;
        List<PathQuestion> first = schooling.firstQuestions();
        if (!first.isEmpty()) askPath(first);
        else head.getChildren().setAll(next());
    }

    private Node next() {
        Lesson lesson = schooling.next().orElse(null);
        List<Refresher.Card> due = schooling.refresher();
        HBox line = new HBox();
        line.getStyleClass().add("next-lesson");
        line.setAlignment(Pos.CENTER_LEFT);
        VBox words = new VBox();
        words.getStyleClass().add("next-words");
        words.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(words, Priority.ALWAYS);
        if (lesson == null) {
            line.getChildren().addAll(AdvisorPortrait.of(advisor(Advisor.TRADE), 48), words);
            words.getChildren().add(Article.words(schooling.library().lessons().isEmpty() ? "Die Lektionen lassen sich gerade nicht lesen."
                    : "Du bist mit allen Lektionen durch.", "next-title"));
        } else {
            line.getChildren().addAll(AdvisorPortrait.of(advisor(lesson.advisor()), 48), words);
            boolean broken = lesson.id().equals(schooling.progress().broken());
            words.getChildren().addAll(
                    Article.words(broken ? "Hier hast du aufgehört" : schooling.progress().done().isEmpty() ? "Damit fängst du am besten an" : "Weiter geht es mit", "article-note"),
                    Article.words(lesson.title(), "next-title"),
                    Article.words(lesson.opening(), "article-note"));
            Button start = Article.primary("Starten", Icons.PLAY, () -> school.start(lesson.id()));
            start.setId("school-start");
            start.setAccessibleText("Starten: " + lesson.title());
            start.setTooltip(new Tooltip(lesson.minutes() + " Minuten. Der Berater zeigt es im Programm, danach probierst du es selbst."));
            start.disableProperty().bind(school.player().isNull());
            line.getChildren().add(start);
        }
        if (!due.isEmpty()) {
            Button refresh = Article.button(new Article.Link(due.size() == 1 ? "Eine Frage auffrischen" : due.size() + " Fragen auffrischen", Icons.REFRESH, () -> refresh(due)));
            refresh.setId("school-refresh");
            refresh.setMinWidth(Region.USE_PREF_SIZE);
            refresh.setTooltip(new Tooltip("Kurze Fragen aus Lektionen, die ein paar Tage her sind."));
            line.getChildren().add(refresh);
        }
        return line;
    }

    /** Asks what decides the order of the courses; every question can be left out. */
    void askPath(List<PathQuestion> questions) {
        asking = true;
        path(questions, 0, new LinkedHashMap<>());
    }

    private void path(List<PathQuestion> questions, int at, Map<PathQuestion, Integer> answers) {
        if (at >= questions.size()) {
            asking = false;
            schooling.answered(answers);
            refresh();
            return;
        }
        PathQuestion question = questions.get(at);
        QuestionCard card = new QuestionCard(question.ask(), question.choices().stream().map(PathQuestion.Choice::text).toList(), index -> {
            answers.put(question, index);
            path(questions, at + 1, answers);
        }).mark(schooling.answer(question));
        Button skip = Article.button(new Article.Link("Überspringen", null, () -> path(questions, at + 1, answers)));
        round("Dein Weg durch die Schule", at, questions.size(), card, skip);
    }

    private void refresh(List<Refresher.Card> due) {
        asking = true;
        recall(due, 0);
    }

    private void recall(List<Refresher.Card> due, int at) {
        if (at >= due.size()) {
            asking = false;
            refresh();
            return;
        }
        Refresher.Card asked = due.get(at);
        Button on = Article.primary(at + 1 == due.size() ? "Fertig" : "Weiter", null, () -> recall(due, at + 1));
        on.setVisible(false);
        Button source = Article.button(new Article.Link(asked.lesson().title(), Icons.SCHOOL, () -> school.showLesson(asked.lesson().id())));
        source.setTooltip(new Tooltip("Aus dieser Lektion stammt die Frage"));
        QuestionCard card = QuestionCard.of(asked.question(), order, right -> {
            schooling.answered(asked.lesson(), asked.question(), right);
            on.setVisible(true);
        });
        round("Auffrischen", at, due.size(), card, source, on);
    }

    private void round(String title, int at, int of, QuestionCard card, Node... below) {
        Label name = new Label(title), number = new Label((at + 1) + " von " + of);
        name.getStyleClass().add("article-heading");
        number.getStyleClass().add("article-note");
        HBox top = new HBox(name, number);
        top.getStyleClass().add("round-top");
        top.setAlignment(Pos.BASELINE_LEFT);
        HBox bottom = new HBox(below);
        bottom.getStyleClass().add("round-bottom");
        VBox round = new VBox(top, card, bottom);
        round.getStyleClass().add("round");
        head.getChildren().setAll(round);
    }

    // ── Courses and lessons ────────────────────────────────────

    private void show() {
        String id = school.course().get();
        if (id.equals(REPLAY) && school.replay().isPresent()) {
            openReplay();
            return;
        }
        closeReplay();
        Course course = schooling.library().course(id).orElse(null);
        if (course == null) {
            // The first time the course of the next lesson lies open.
            course = schooling.next().flatMap(schooling.library()::courseOf).or(() -> schooling.library().courses().stream().findFirst()).orElse(null);
        }
        if (course == null) {
            scroll.setContent(new EmptyState(Icons.SCHOOL, "Hier gibt es noch keine Lektionen."));
            return;
        }
        select(course.id());
        Lesson lesson = schooling.library().lesson(school.lesson().get()).orElse(null);
        double at = scroll.getVvalue();
        Object before = scroll.getUserData();
        Object now = lesson == null ? course.id() : lesson.id();
        // A lesson that lies open stays as it is: built anew, the question just answered would lose its answer.
        if (lesson != null && now.equals(before)) return;
        scroll.setContent(lesson == null ? lessons(course) : read(lesson));
        scroll.setUserData(now);
        // A tick that changed must not throw the reader back to the top.
        scroll.setVvalue(now.equals(before) ? at : 0);
    }

    private void select(String id) {
        showing = true;
        try {
            courses.getSelectionModel().select(id);
        } finally {
            showing = false;
        }
    }

    private Node lessons(Course course) {
        VBox list = new VBox();
        list.getStyleClass().add("lessons");
        VBox top = new VBox(Article.words(course.title(), "article-title"), Article.words(course.audience(), "article-note"));
        top.getStyleClass().add("lessons-top");
        list.getChildren().add(top);
        int number = 0;
        for (Lesson lesson : schooling.library().lessons(course)) list.getChildren().add(row(lesson, ++number));
        return list;
    }

    private Node row(Lesson lesson, int number) {
        Schooling.Standing standing = schooling.standing(lesson);
        StackPane sign = new StackPane(standing == Schooling.Standing.OPEN ? new Label(Integer.toString(number)) : Icons.of(Icons.CHECK, 12));
        sign.getStyleClass().addAll("lesson-sign", standing.name().toLowerCase(java.util.Locale.ROOT));
        if (standing != Schooling.Standing.OPEN) {
            Tooltip.install(sign, new Tooltip(standing == Schooling.Standing.DONE ? "Gemacht" : "Das kannst du schon"));
        }
        VBox words = new VBox(Article.words(lesson.title(), "lesson-title"), Article.words(lesson.opening(), "article-note"));
        HBox.setHgrow(words, Priority.ALWAYS);
        Label minutes = new Label(lesson.minutes() + " Min.");
        minutes.getStyleClass().add("article-note");
        minutes.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(sign, words, minutes, play(lesson));
        row.getStyleClass().add("lesson-row");
        row.setAlignment(Pos.CENTER_LEFT);
        row.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) school.lesson().set(lesson.id());
        });
        row.setOnContextMenuRequested(event -> menu(lesson).show(row, event.getScreenX(), event.getScreenY()));
        return row;
    }

    private IconButton play(Lesson lesson) {
        IconButton play = new IconButton(Icons.PLAY, "Starten").enlarge();
        play.setAccessibleText("Starten: " + lesson.title());
        play.disableProperty().bind(school.player().isNull());
        play.setOnAction(event -> school.start(lesson.id()));
        return play;
    }

    private ContextMenu menu(Lesson lesson) {
        MenuItem start = new MenuItem("Starten");
        start.setDisable(school.player().get() == null);
        start.setOnAction(event -> school.start(lesson.id()));
        CheckMenuItem known = new CheckMenuItem("Kann ich schon");
        known.setSelected(schooling.standing(lesson) != Schooling.Standing.OPEN);
        known.setDisable(schooling.standing(lesson) == Schooling.Standing.DONE);
        known.setOnAction(event -> schooling.known(lesson, known.isSelected()));
        ContextMenu menu = new ContextMenu(start, known);
        menu.setAutoHide(true);
        return menu;
    }

    // ── A lesson to read ───────────────────────────────────────

    private Node read(Lesson lesson) {
        Button back = Article.button(new Article.Link(schooling.library().courseOf(lesson).map(Course::title).orElse("Zurück"), Icons.ARROW_LEFT,
                () -> school.lesson().set("")));
        back.getStyleClass().setAll("button", "school-back");
        Button start = Article.primary("Starten", Icons.PLAY, () -> school.start(lesson.id()));
        start.setAccessibleText("Starten: " + lesson.title());
        start.disableProperty().bind(school.player().isNull());
        Article page = new Article().title(lesson.title()).note(lesson.minutes() + " Minuten").actions(start).text(lesson.opening());
        String shown = "";
        for (LessonStep step : lesson.steps()) {
            switch (step) {
                case LessonStep.Say say -> {
                    page.text(say.say());
                    // Told step by step, a picture stays while it is talked about; on a page it stands there once.
                    if (!say.picture().equals(shown)) picture(say.picture(), page);
                    if (!say.picture().isEmpty()) shown = say.picture();
                }
                case LessonStep.Task task -> page.box("Selbst machen", task.task());
                case LessonStep.Question question -> page.add(QuestionCard.of(question, order,
                        right -> schooling.answered(lesson, question, right)));
                case LessonStep.Replay exercise -> {
                    if (!exercise.say().isEmpty()) page.text(exercise.say());
                }
            }
        }
        page.box("Zum Merken", lesson.remember());
        List<Article.Link> terms = new ArrayList<>();
        for (String name : lesson.terms()) {
            schooling.library().term(name).ifPresent(term -> terms.add(new Article.Link(term.term(), null, () -> school.showTerm(term.term()))));
        }
        page.links("Begriffe", terms);
        page.links("Danach passt", lesson.next().stream().flatMap(id -> schooling.library().lesson(id).stream())
                .map(next -> new Article.Link(next.title(), Icons.SCHOOL, () -> school.showLesson(next.id()))).toList());
        page.sources(lesson.sources(), lesson.asOf());
        VBox whole = new VBox(back, page);
        whole.getStyleClass().add("reading");
        return whole;
    }

    static void picture(String name, Article page) {
        Node picture = picture(name);
        if (picture != null) page.add(picture);
    }

    /** The picture of this name, or null when there is none that can be drawn. */
    static Node picture(String name) {
        String svg = name.isEmpty() ? null : SchoolFiles.picture(name);
        if (svg == null) return null;
        try {
            SvgPicture drawing = new SvgPicture(svg);
            // Larger than drawn, its words would shout beside the text.
            drawing.setMaxWidth(Region.USE_PREF_SIZE);
            StackPane frame = new StackPane(drawing);
            frame.getStyleClass().add("lesson-picture");
            return frame;
        } catch (IllegalArgumentException unreadable) {
            return null;
        }
    }

    // ── Exercises on old prices ────────────────────────────────

    /** The exercises fill the page: a chart to decide on needs the room. */
    private void openReplay() {
        if (replay != null) return;
        replay = school.replay().orElseThrow().open(null, 0, school.context(), workspace, () -> Platform.runLater(() -> {
            if (school.course().get().equals(REPLAY)) school.course().set("");
        }));
        pages.setVisible(false);
        getChildren().add(replay.node());
    }

    private void closeReplay() {
        if (replay == null) return;
        getChildren().remove(replay.node());
        replay.close();
        replay = null;
        pages.setVisible(true);
    }

    /** What is painted on this page, for the advisors; null while there are only controls. */
    demo.ui.fx.present.Presentable presentable() {
        return replay == null ? null : replay.presentable();
    }

    static Advisor advisor(String id) {
        return Advisor.staff().stream().filter(advisor -> advisor.id().equals(id)).findFirst().orElse(Advisor.staff().get(0));
    }

    private final class CourseCell extends ListCell<String> {
        private final Label title = Article.words("", "course-title");
        private final Label count = new Label();
        private final HBox line = new HBox(title, count);

        CourseCell() {
            count.getStyleClass().add("article-note");
            count.setMinWidth(Region.USE_PREF_SIZE);
            line.getStyleClass().add("course-line");
            line.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(title, Priority.ALWAYS);
            title.setMaxWidth(Double.MAX_VALUE);
            // The title wraps inside the list instead of pushing its end out of sight.
            setPrefWidth(0);
        }

        @Override protected void updateItem(String id, boolean empty) {
            super.updateItem(id, empty);
            setText(null);
            if (empty || id == null) {
                setGraphic(null);
                return;
            }
            if (id.equals(REPLAY)) {
                title.setText("Zeitreise");
                count.setText("");
                count.setGraphic(Icons.of(Icons.CLOCK, 13));
            } else {
                Course course = schooling.library().course(id).orElseThrow();
                List<Lesson> lessons = schooling.library().lessons(course);
                long through = lessons.stream().filter(lesson -> schooling.standing(lesson) != Schooling.Standing.OPEN).count();
                title.setText(course.title());
                boolean all = through == lessons.size();
                count.setText(all ? "" : through + "/" + lessons.size());
                count.setGraphic(all ? Icons.of(Icons.CHECK, 13) : null);
            }
            setGraphic(line);
        }
    }
}
