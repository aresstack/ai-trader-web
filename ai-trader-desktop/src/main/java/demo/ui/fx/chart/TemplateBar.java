package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.application.chart.template.ChartTemplate;
import com.aresstack.aitrader.application.chart.template.ChartTemplate.Part;
import com.aresstack.aitrader.application.chart.template.ChartTemplates;
import com.aresstack.aitrader.application.chart.template.ChartedKind;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The row for the chart templates: choosing one applies it to the chart, the plus saves how the chart looks as a new one, and
 * the button beside it looks after the chosen one. Names are entered in the row itself, so that a popup around it stays open.
 */
public final class TemplateBar extends VBox implements AutoCloseable {
    /** The chart the row works for. */
    public interface Chart {
        ChartSettings now();

        void take(ChartSettings settings);
    }

    private enum Mode { CREATE, RENAME, DELETE }

    private final ChartTemplates templates;
    private final Set<Part> offered;
    private final Chart chart;
    private final Subscription changes;
    private final CompactComboBox<ChartTemplate> choice = new CompactComboBox<>(ChartTemplate::name);
    private final IconButton save = new IconButton(Icons.PLUS, "So wie der Chart jetzt aussieht als Vorlage speichern");
    private final IconButton more = new IconButton(Icons.MORE, "Vorlage verwalten");
    private final ContextMenu actions = new ContextMenu();
    private final Label contents = new Label();
    private final TextField name = new TextField();
    private final Map<Part, CheckBox> parts = new EnumMap<>(Part.class);
    private final HBox holds = new HBox(12);
    private final Label question = new Label();
    private final Button confirm = new Button();
    private final Button cancel = new Button("Abbrechen");
    private final HBox editor = new HBox(6);
    private final Label message = new Label();
    private Mode mode;
    private String editedId;
    /** The template chosen last; it stays the one that is looked after while the chart is changed. */
    private String selectedId;
    private boolean updating;

    /** @param offered the parts this chart can take; of a template only these are applied */
    public TemplateBar(ChartTemplates templates, Set<Part> offered, Chart chart) {
        super(4);
        this.templates = templates;
        this.offered = EnumSet.copyOf(offered);
        this.chart = chart;
        setId("chart-templates");
        Label title = new Label("Vorlagen");
        title.getStyleClass().add("caption");
        choice.setId("chart-template-choice");
        choice.setAccessibleText("Vorlage");
        choice.setPromptText("Vorlage anwenden …");
        choice.setMaxWidth(Double.MAX_VALUE);
        choice.setMinWidth(0);
        choice.setCellFactory(list -> new Entry());
        HBox.setHgrow(choice, Priority.ALWAYS);
        choice.valueProperty().addListener((observable, before, value) -> {
            if (updating) return;
            selectedId = value == null ? null : value.id();
            if (value != null) apply(value);
        });
        save.setId("chart-template-save");
        save.setOnAction(event -> create());
        more.setId("chart-template-more");
        AdvisorMay.open(more, this::actionItems).setOnAction(event -> {
            actions.getItems().setAll(actionItems());
            actions.show(more, Side.BOTTOM, 0, 2);
        });
        HBox row = new HBox(6, choice, save, more);
        row.setAlignment(Pos.CENTER_LEFT);
        contents.getStyleClass().add("caption");
        contents.setWrapText(true);
        contents.setId("chart-template-contents");

        name.setId("chart-template-name");
        name.setPromptText("Name der Vorlage");
        name.setPrefHeight(Ui.CONTROL_HEIGHT);
        HBox.setHgrow(name, Priority.ALWAYS);
        name.setOnAction(event -> confirm());
        name.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                closeEditor();
                event.consume();
            }
        });
        for (Part part : Part.values()) {
            if (!offered.contains(part)) continue;
            CheckBox box = new CheckBox(part.label());
            box.setId("chart-template-part-" + part.name().toLowerCase(java.util.Locale.ROOT));
            box.setSelected(true);
            box.setTooltip(new Tooltip(switch (part) {
                case INDICATORS -> "Indikatoren mit Einstellungen, Farben und Tönen, dazu das Volumen";
                case LOOK -> "Kerzen oder Linie, Vergleiche, Muster und Indexbeiträge";
                case TIME -> "Zeitraum und Intervall";
            }));
            box.selectedProperty().addListener((observable, before, on) -> confirm.setDisable(parts.values().stream().noneMatch(CheckBox::isSelected)));
            parts.put(part, box);
        }
        holds.getChildren().setAll(parts.values());
        question.setMaxWidth(Double.MAX_VALUE);
        question.setWrapText(true);
        HBox.setHgrow(question, Priority.ALWAYS);
        confirm.setId("chart-template-confirm");
        confirm.setOnAction(event -> confirm());
        cancel.setOnAction(event -> closeEditor());
        editor.setAlignment(Pos.CENTER_LEFT);
        message.getStyleClass().add("caption");
        message.setWrapText(true);
        getChildren().addAll(title, row, contents);
        changes = templates.observe(set -> {
            if (Platform.isFxApplicationThread()) refresh();
            else Platform.runLater(this::refresh);
        });
        refresh();
    }

    /** The name of a template with what it holds, one below the other. */
    private static final class Entry extends ListCell<ChartTemplate> {
        private final Label name = new Label(), holds = new Label();
        private final VBox box = new VBox(name, holds);

        Entry() {
            holds.getStyleClass().add("caption");
        }

        @Override protected void updateItem(ChartTemplate item, boolean empty) {
            super.updateItem(item, empty);
            setText(null);
            setGraphic(empty || item == null ? null : box);
            if (empty || item == null) return;
            name.setText(item.name());
            holds.setText(TemplateText.of(item));
        }
    }

    /** The templates again, with the one the chart looks like, else the one chosen last: that one is still looked after. */
    public void refresh() {
        updating = true;
        try {
            List<ChartTemplate> all = offered(templates);
            choice.getItems().setAll(all);
            ChartSettings now = chart.now();
            ChartTemplate last = all.stream().filter(template -> template.id().equals(selectedId)).findFirst().orElse(null);
            ChartTemplate chosen = last != null && part(last).matches(now) ? last
                    : all.stream().filter(template -> part(template).matches(now)).findFirst().orElse(last);
            selectedId = chosen == null ? null : chosen.id();
            choice.setValue(chosen);
            String told = chosen == null ? "" : part(chosen).matches(now) ? TemplateText.of(chosen) : "Der Chart weicht davon ab.";
            contents.setText(told);
            contents.setManaged(!told.isEmpty());
            contents.setVisible(!told.isEmpty());
        } catch (RuntimeException failure) {
            show(failure.getMessage());
        } finally {
            updating = false;
        }
    }

    private List<ChartTemplate> offered(ChartTemplates templates) {
        List<ChartTemplate> all = new ArrayList<>();
        // Where only a part can be taken there is no way back to a whole new chart.
        if (offered.size() == Part.values().length) all.add(ChartTemplate.STANDARD);
        templates.all().stream().filter(template -> template.parts().stream().anyMatch(offered::contains)).forEach(all::add);
        return all;
    }

    /** What of a template this chart can take. */
    private ChartTemplate part(ChartTemplate template) {
        if (offered.containsAll(template.parts())) return template;
        Set<Part> common = EnumSet.copyOf(template.parts());
        common.retainAll(offered);
        return new ChartTemplate(template.id(), template.name(), common, template.settings());
    }

    /** Asks for the name of a new template. */
    public void create() {
        parts.values().forEach(box -> box.setSelected(true));
        edit(Mode.CREATE, null);
    }

    void apply(ChartTemplate template) {
        selectedId = template.id();
        chart.take(part(template).applyTo(chart.now()));
        refresh();
        long unknown = template.settings().overlays().stream().filter(overlay -> IndicatorSpec.fromOverlay(overlay).isEmpty()).count();
        show(unknown == 0 ? "" : unknown + (unknown == 1 ? " Indikator dieser Vorlage kennt" : " Indikatoren dieser Vorlage kennt") + " diese Version nicht.");
    }

    private List<MenuItem> actionItems() {
        ChartTemplate chosen = choice.getValue();
        boolean own = chosen != null && !chosen.equals(ChartTemplate.STANDARD);
        boolean differs = chosen != null && !part(chosen).matches(chart.now());
        MenuItem again = item("Erneut anwenden", differs, () -> apply(chosen));
        MenuItem overwrite = item("Mit diesem Chart überschreiben", own && differs && offered.containsAll(chosen.parts()),
                () -> run(() -> templates.update(chosen.id(), chart.now()), "„" + chosen.name() + "“ zeigt jetzt, was dieser Chart zeigt."));
        MenuItem rename = item("Umbenennen …", own, () -> edit(Mode.RENAME, chosen));
        MenuItem duplicate = item("Duplizieren", own, () -> run(() -> select(templates.duplicate(chosen.id()).id()), "Kopie angelegt."));
        MenuItem delete = item("Löschen …", own, () -> edit(Mode.DELETE, chosen));
        List<MenuItem> items = new ArrayList<>(List.of(again, overwrite, rename, duplicate));
        if (chosen != null) items.add(starts(templates, chosen));
        items.addAll(List.of(new SeparatorMenuItem(), delete));
        return items;
    }

    private static MenuItem item(String text, boolean possible, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setDisable(!possible);
        item.setOnAction(event -> action.run());
        return item;
    }

    /** For which kinds of security a chart starts with a template. */
    static Menu starts(ChartTemplates templates, ChartTemplate template) {
        Menu menu = new Menu("Vorgabe für");
        for (ChartedKind kind : ChartedKind.values()) menu.getItems().add(start(templates, template, kind, kind.label()));
        return menu;
    }

    static CheckMenuItem start(ChartTemplates templates, ChartTemplate template, ChartedKind kind, String label) {
        CheckMenuItem item = new CheckMenuItem(label);
        item.setSelected(template != null && templates.startOf(kind).id().equals(template.id()));
        // The standard is what remains when nothing else is wanted: it can only be chosen, not taken away.
        item.setDisable(template == null || template.equals(ChartTemplate.STANDARD) && item.isSelected());
        item.setOnAction(event -> templates.setStart(kind, item.isSelected() ? template.id() : null));
        return item;
    }

    private void edit(Mode value, ChartTemplate target) {
        mode = value;
        editedId = target == null ? null : target.id();
        editor.getChildren().clear();
        confirm.setDisable(false);
        if (value == Mode.DELETE) {
            question.setText("„" + target.name() + "“ löschen?");
            confirm.setText("Löschen");
            editor.getChildren().addAll(question, confirm, cancel);
        } else {
            name.setText(value == Mode.RENAME ? target.name() : "");
            confirm.setText(value == Mode.RENAME ? "Umbenennen" : "Speichern");
            editor.getChildren().addAll(name, confirm, cancel);
        }
        getChildren().removeAll(editor, holds);
        getChildren().add(2, editor);
        if (value == Mode.CREATE && parts.size() > 1) getChildren().add(3, holds);
        show("");
        if (value == Mode.DELETE) confirm.requestFocus();
        else {
            name.requestFocus();
            name.selectAll();
        }
    }

    private void confirm() {
        if (mode == null || confirm.isDisabled()) return;
        String id = editedId;
        boolean done = switch (mode) {
            case CREATE -> run(() -> {
                Set<Part> wanted = EnumSet.noneOf(Part.class);
                parts.forEach((part, box) -> {
                    if (box.isSelected()) wanted.add(part);
                });
                select(templates.create(name.getText(), wanted, chart.now()).id());
            }, "Vorlage gespeichert.");
            case RENAME -> run(() -> templates.rename(id, name.getText()), "");
            case DELETE -> run(() -> templates.delete(id), "Vorlage gelöscht.");
        };
        if (done) closeEditor();
    }

    private void select(String id) {
        selectedId = id;
        refresh();
    }

    private void closeEditor() {
        mode = null;
        editedId = null;
        getChildren().removeAll(editor, holds);
    }

    private boolean run(Runnable action, String success) {
        try {
            action.run();
            show(success);
            return true;
        } catch (RuntimeException failure) {
            show(failure.getMessage());
            return false;
        }
    }

    private void show(String text) {
        message.setText(Objects.requireNonNullElse(text, ""));
        boolean visible = !message.getText().isEmpty();
        if (visible && !getChildren().contains(message)) getChildren().add(message);
        if (!visible) getChildren().remove(message);
    }

    /** What the row says it did last, for tests. */
    Optional<String> said() {
        return getChildren().contains(message) ? Optional.of(message.getText()) : Optional.empty();
    }

    @Override public void close() {
        changes.close();
        actions.hide();
    }
}
