package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryPage;
import javafx.animation.PauseTransition;
import javafx.geometry.Orientation;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * The stories of a news window, one row each, in sections. New stories do not move what the user looks at: the row at the
 * top stays where it is unless the list stands at its beginning, and the chosen story stays chosen.
 */
final class StoryList extends ListView<StoryList.Row> {
    /**
     * @param caption the title of the section this row begins; empty for the other rows
     * @param fresh   whether that section came in since the user last looked
     * @param dated   whether the caption tells the day
     */
    record Row(NewsStory story, String caption, boolean fresh, boolean dated) {
    }

    /** So many rows before the end the list wants to know what comes further back. */
    private static final int AHEAD = 5;

    private final StoryRow.Voice voice;
    private final Consumer<List<NewsStory>> onSeen;
    private final PauseTransition resting = new PauseTransition(Duration.millis(250));
    private Consumer<NewsStory> onChosen = story -> { };
    private Consumer<NewsStory> onOpen = story -> { };
    private Runnable onEnd = () -> { };
    private final Set<Cell> cells = Collections.newSetFromMap(new WeakHashMap<>());
    private VirtualFlow<?> watched;
    private boolean arranging;
    /** So many rows answer what the window was asked for; what else matters stands below them. */
    private int found;

    /** @param onSeen told the stories on screen once the list rests, so that only those are translated and measured */
    StoryList(StoryRow.Voice voice, Consumer<List<NewsStory>> onSeen) {
        this.voice = voice;
        this.onSeen = onSeen;
        setId("news-list");
        setAccessibleText("Meldungen");
        getStyleClass().add("story-list");
        setMinSize(0, 0);
        setCellFactory(list -> new Cell());
        resting.setOnFinished(event -> rested());
        // Behind another tab nothing is on screen, and the list may have moved there.
        sceneProperty().addListener((observable, before, now) -> {
            if (now != null) resting.playFromStart();
        });
        getSelectionModel().selectedItemProperty().addListener((observable, before, now) -> {
            if (!arranging && now != null) onChosen.accept(now.story());
        });
    }

    /** Called when the user goes to a story, also with the arrow keys. */
    void setOnChosen(Consumer<NewsStory> handler) {
        onChosen = handler;
    }

    /** Called when the user clicks a story, also the one they are on already. */
    void setOnOpen(Consumer<NewsStory> handler) {
        onOpen = handler;
    }

    /** Called when the end of what the window was asked for comes in sight. */
    void setOnEnd(Runnable handler) {
        onEnd = handler;
    }

    Optional<NewsStory> chosen() {
        return Optional.ofNullable(getSelectionModel().getSelectedItem()).map(Row::story);
    }

    /** @return whether other rows stand there now, or the same ones in another order */
    boolean show(StoryPage page) {
        List<Row> rows = new ArrayList<>();
        for (StoryPage.Section section : page.sections()) {
            boolean first = true;
            for (NewsStory story : section.stories()) {
                rows.add(new Row(story, first ? section.caption() : "", section.fresh(), section.dated()));
                first = false;
            }
        }
        found = page.found().size();
        resting.playFromStart();
        if (rows.equals(getItems())) {
            update();
            return false;
        }
        if (sameOrder(rows)) {
            // Nothing moves when a story only got another source or another weight.
            arranging = true;
            try {
                for (int k = 0; k < rows.size(); k++) if (!rows.get(k).equals(getItems().get(k))) getItems().set(k, rows.get(k));
            } finally {
                arranging = false;
            }
            update();
            return false;
        }
        NewsStory chosen = chosen().orElse(null);
        int top = firstVisible();
        NewsStory anchor = top >= 0 && top < getItems().size() ? getItems().get(top).story() : null;
        arranging = true;
        try {
            getItems().setAll(rows);
            getSelectionModel().clearSelection();
            if (chosen != null) indexOf(chosen).ifPresent(getSelectionModel()::select);
        } finally {
            arranging = false;
        }
        scrollTo(anchor == null ? 0 : indexOf(anchor).orElse(0));
        return true;
    }

    private boolean sameOrder(List<Row> rows) {
        if (rows.size() != getItems().size()) return false;
        for (int k = 0; k < rows.size(); k++) if (!rows.get(k).story().id().equals(getItems().get(k).story().id())) return false;
        return true;
    }

    /** Writes the rows on screen again, e.g. because a translation came in or a story is not new any more. */
    void update() {
        cells.forEach(Cell::write);
    }

    /** Chooses a story as if the user had clicked it. */
    void choose(NewsStory story) {
        indexOf(story).ifPresent(index -> {
            getSelectionModel().clearAndSelect(index);
            reveal(index);
        });
    }

    /** Marks a story as the open one without telling anybody, e.g. the first one when the window opens. */
    void mark(NewsStory story) {
        arranging = true;
        try {
            if (story == null) getSelectionModel().clearSelection();
            else indexOf(story).ifPresent(getSelectionModel()::select);
        } finally {
            arranging = false;
        }
    }

    /** Goes to the next story, or back with a negative number; false at either end. */
    boolean step(int by) {
        int from = getSelectionModel().getSelectedIndex();
        int to = from < 0 ? 0 : from + by;
        if (to < 0 || to >= getItems().size()) return false;
        getSelectionModel().clearAndSelect(to);
        reveal(to);
        return true;
    }

    /** The same event under a later look: a report that came in may have given it another id. */
    Optional<Integer> indexOf(NewsStory story) {
        for (int k = 0; k < getItems().size(); k++) if (getItems().get(k).story().id().equals(story.id())) return Optional.of(k);
        for (int k = 0; k < getItems().size(); k++) {
            if (getItems().get(k).story().holds(story.id()) || story.holds(getItems().get(k).story().id())) return Optional.of(k);
        }
        return Optional.empty();
    }

    private void reveal(int index) {
        VirtualFlow<?> flow = flow();
        if (flow == null || flow.getFirstVisibleCell() == null) {
            scrollTo(index);
            return;
        }
        // The chosen row and the one after it stay in sight, so the user sees what comes next.
        if (index <= flow.getFirstVisibleCell().getIndex()) flow.scrollTo(Math.max(0, index - 1));
        else if (index >= flow.getLastVisibleCell().getIndex() - 1) flow.scrollTo(Math.max(0, flow.getFirstVisibleCell().getIndex() + index + 1 - flow.getLastVisibleCell().getIndex()));
    }

    /** The row at the upper edge; -1 while the list stands at its beginning, where new stories may push it down. */
    private int firstVisible() {
        VirtualFlow<?> flow = flow();
        if (flow == null || flow.getFirstVisibleCell() == null || flow.getPosition() <= 0.0001) return -1;
        return flow.getFirstVisibleCell().getIndex();
    }

    private VirtualFlow<?> flow() {
        return lookup(".virtual-flow") instanceof VirtualFlow<?> flow ? flow : null;
    }

    @Override protected void layoutChildren() {
        super.layoutChildren();
        VirtualFlow<?> flow = flow();
        if (flow == null || flow == watched) return;
        watched = flow;
        flow.positionProperty().addListener(observable -> resting.playFromStart());
        flow.heightProperty().addListener(observable -> resting.playFromStart());
        resting.playFromStart();
    }

    /**
     * The rows on screen are what the user reads now. A cell alone cannot tell: the list also fills cells nobody sees,
     * to learn how high the rows further down are.
     */
    private void rested() {
        VirtualFlow<?> flow = flow();
        if (flow == null || getScene() == null || flow.getFirstVisibleCell() == null) return;
        int first = flow.getFirstVisibleCell().getIndex(), last = Math.min(getItems().size() - 1, flow.getLastVisibleCell().getIndex());
        if (first <= last) onSeen.accept(getItems().subList(Math.max(0, first), last + 1).stream().map(Row::story).toList());
        if (last >= 0 && last >= found - AHEAD) onEnd.run();
    }

    /** Says again which stories are on screen, e.g. once translating is possible again. */
    void tellSeen() {
        resting.playFromStart();
    }

    /** A story and, where it begins a section, the title of that above it. */
    private final class Entry extends Region {
        private final Label caption = new Label();
        private final StoryRow row = new StoryRow(voice);

        Entry() {
            caption.getStyleClass().add("story-caption");
            getChildren().addAll(caption, row);
        }

        void show(Row item) {
            caption.setVisible(!item.caption().isEmpty());
            caption.setText(item.caption());
            caption.getStyleClass().remove("fresh");
            if (item.fresh()) caption.getStyleClass().add("fresh");
            row.show(item.story(), item.dated());
        }

        private double above() {
            return caption.isVisible() ? Math.ceil(caption.prefHeight(-1)) : 0;
        }

        @Override public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }

        @Override protected double computePrefWidth(double height) {
            // Never wider than the list, so it never scrolls sideways.
            return 0;
        }

        @Override protected double computePrefHeight(double width) {
            return above() + row.prefHeight(width);
        }

        @Override protected void layoutChildren() {
            double above = above();
            caption.resizeRelocate(0, 0, getWidth(), above);
            row.resizeRelocate(0, above, getWidth(), Math.max(0, getHeight() - above));
        }
    }

    private final class Cell extends ListCell<Row> {
        private final Entry entry = new Entry();

        Cell() {
            cells.add(this);
            getStyleClass().add("story-cell");
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && getItem() != null) onOpen.accept(getItem().story());
            });
        }

        @Override protected void updateItem(Row item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                return;
            }
            entry.show(item);
            setGraphic(entry);
        }

        void write() {
            if (isEmpty() || getItem() == null) return;
            entry.show(getItem());
            requestLayout();
        }

        @Override protected double computePrefWidth(double height) {
            return 0;
        }

        @Override protected double computePrefHeight(double width) {
            return getGraphic() == null ? super.computePrefHeight(width) : entry.prefHeight(width);
        }

        @Override protected void layoutChildren() {
            super.layoutChildren();
            if (getGraphic() != null) entry.resizeRelocate(0, 0, getWidth(), getHeight());
        }
    }
}
