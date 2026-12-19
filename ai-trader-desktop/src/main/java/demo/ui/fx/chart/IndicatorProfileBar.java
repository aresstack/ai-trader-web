package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.profiles.IndicatorProfile;
import com.aresstack.aitrader.application.profiles.IndicatorProfiles;
import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Profile row of the indicator popup: choosing a profile applies its indicators to the chart,
 * the plus button saves the current indicators as a new profile and the more button manages the
 * chosen one. Names are entered inline so the auto-hiding popup stays open.
 */
public final class IndicatorProfileBar extends VBox {
    private enum Mode { CREATE, RENAME, DELETE }

    private final Supplier<List<IndicatorSpec>> current;
    private final Consumer<List<IndicatorSpec>> apply;
    private final CompactComboBox<IndicatorProfile> choice = new CompactComboBox<>();
    private final IconButton save = new IconButton(Icons.PLUS, "Aktuelle Indikatoren als Profil speichern");
    private final IconButton more = new IconButton(Icons.MORE, "Profil verwalten");
    private final ContextMenu actions = new ContextMenu();
    private final TextField name = new TextField();
    private final Label question = new Label();
    private final Button confirm = new Button();
    private final Button cancel = new Button("Abbrechen");
    private final HBox editor = new HBox(6);
    private final Label message = new Label();
    private IndicatorProfiles profiles;
    private Subscription subscription;
    private Mode mode;
    private String editedId;
    /** Profile chosen by the user; stays the management target while its indicators are edited. */
    private String selectedId;
    private boolean updating;

    public IndicatorProfileBar(Supplier<List<IndicatorSpec>> current, Consumer<List<IndicatorSpec>> apply) {
        super(4);
        this.current = current;
        this.apply = apply;
        setId("indicator-profiles");
        Label title = new Label("Profile");
        title.getStyleClass().add("caption");
        choice.setId("indicator-profile-choice");
        choice.setPromptText("Profil anwenden …");
        choice.setMaxWidth(Double.MAX_VALUE);
        choice.setLabel(this::label);
        HBox.setHgrow(choice, Priority.ALWAYS);
        choice.valueProperty().addListener((observable, oldValue, value) -> {
            if (updating) return;
            selectedId = value == null ? null : value.id();
            if (value != null) applyProfile(value);
        });
        save.setId("indicator-profile-save");
        save.setOnAction(event -> edit(Mode.CREATE, null));
        more.setId("indicator-profile-more");
        more.setOnAction(event -> {
            IndicatorProfile chosen = choice.getValue();
            if (chosen == null) {
                show("Zuerst ein Profil wählen.");
                return;
            }
            actions.getItems().setAll(actionItems(chosen));
            actions.show(more, Side.BOTTOM, 0, 2);
        });
        HBox row = new HBox(6, choice, save, more);
        row.setAlignment(Pos.CENTER_LEFT);

        name.setId("indicator-profile-name");
        name.setPromptText("Profilname");
        name.setPrefHeight(Ui.CONTROL_HEIGHT);
        HBox.setHgrow(name, Priority.ALWAYS);
        name.setOnAction(event -> confirm());
        name.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                closeEditor();
                event.consume();
            }
        });
        question.setMaxWidth(Double.MAX_VALUE);
        question.setWrapText(true);
        HBox.setHgrow(question, Priority.ALWAYS);
        confirm.setId("indicator-profile-confirm");
        confirm.setDefaultButton(false);
        confirm.setOnAction(event -> confirm());
        cancel.setOnAction(event -> closeEditor());
        editor.setAlignment(Pos.CENTER_LEFT);
        message.getStyleClass().add("caption");
        message.setWrapText(true);
        getChildren().addAll(title, row);
        setManaged(false);
        setVisible(false);
    }

    /** Connect the shared profiles; without them the row stays hidden. */
    public void setProfiles(IndicatorProfiles value) {
        if (subscription != null) subscription.close();
        subscription = null;
        profiles = value;
        setManaged(value != null);
        setVisible(value != null);
        if (value != null) subscription = value.observe(set -> {
            if (Platform.isFxApplicationThread()) refresh();
            else Platform.runLater(this::refresh);
        });
        refresh();
    }

    /** Reload the list and select the profile that matches the chart's indicators, if any. */
    public void refresh() {
        if (profiles == null) return;
        updating = true;
        try {
            List<IndicatorProfile> all = profiles.all();
            choice.getItems().setAll(all);
            List<OverlaySpec> overlays = overlays(current.get());
            IndicatorProfile chosen = all.stream().filter(profile -> profile.id().equals(selectedId)).findFirst()
                    .orElseGet(() -> all.stream().filter(profile -> profile.indicators().equals(overlays)).findFirst().orElse(null));
            selectedId = chosen == null ? null : chosen.id();
            choice.setValue(chosen);
        } catch (RuntimeException failure) {
            show(failure.getMessage());
        } finally {
            updating = false;
        }
    }

    public void close() {
        setProfiles(null);
    }

    private List<MenuItem> actionItems(IndicatorProfile chosen) {
        MenuItem reapply = new MenuItem("Erneut anwenden (Änderungen verwerfen)");
        reapply.setOnAction(event -> applyProfile(chosen));
        MenuItem overwrite = new MenuItem("Mit aktuellen Indikatoren überschreiben");
        overwrite.setOnAction(event -> run(() -> profiles.update(chosen.id(), overlays(current.get())),
                "„" + chosen.name() + "“ aktualisiert."));
        MenuItem rename = new MenuItem("Umbenennen …");
        rename.setOnAction(event -> edit(Mode.RENAME, chosen));
        MenuItem duplicate = new MenuItem("Duplizieren");
        duplicate.setOnAction(event -> run(() -> select(profiles.duplicate(chosen.id()).id()), "Kopie angelegt."));
        boolean isDefault = isDefault(chosen);
        CheckMenuItem standard = new CheckMenuItem("Standard für neue Charts");
        standard.setSelected(isDefault);
        standard.setOnAction(event -> run(() -> profiles.setDefault(isDefault ? null : chosen.id()),
                isDefault ? "Kein Standardprofil mehr." : "Neue Charts starten mit „" + chosen.name() + "“."));
        MenuItem delete = new MenuItem("Löschen …");
        delete.setOnAction(event -> edit(Mode.DELETE, chosen));
        return List.of(reapply, overwrite, rename, duplicate, standard, new SeparatorMenuItem(), delete);
    }

    private void applyProfile(IndicatorProfile profile) {
        List<IndicatorSpec> specs = profile.indicators().stream().map(IndicatorSpec::fromOverlay)
                .flatMap(Optional::stream).toList();
        int skipped = profile.indicators().size() - specs.size();
        apply.accept(specs);
        show(skipped == 0 ? "" : skipped + " Indikator(en) dieser Version unbekannt und übersprungen.");
    }

    private void edit(Mode value, IndicatorProfile target) {
        mode = value;
        editedId = target == null ? null : target.id();
        editor.getChildren().clear();
        if (value == Mode.DELETE) {
            question.setText("„" + target.name() + "“ löschen?");
            confirm.setText("Löschen");
            editor.getChildren().addAll(question, confirm, cancel);
        } else {
            name.setText(value == Mode.RENAME ? target.name() : "");
            confirm.setText(value == Mode.RENAME ? "Umbenennen" : "Speichern");
            editor.getChildren().addAll(name, confirm, cancel);
        }
        if (!getChildren().contains(editor)) getChildren().add(2, editor);
        show("");
        if (value == Mode.DELETE) confirm.requestFocus();
        else {
            name.requestFocus();
            name.selectAll();
        }
    }

    private void confirm() {
        if (mode == null || profiles == null) return;
        Mode done = mode;
        String id = editedId;
        boolean ok = switch (done) {
            case CREATE -> run(() -> {
                IndicatorProfile created = profiles.create(name.getText(), overlays(current.get()));
                select(created.id());
            }, "Profil gespeichert.");
            case RENAME -> run(() -> profiles.rename(id, name.getText()), "Profil umbenannt.");
            case DELETE -> run(() -> profiles.delete(id), "Profil gelöscht.");
        };
        if (ok) closeEditor();
    }

    private void select(String id) {
        updating = true;
        try {
            selectedId = id;
            choice.getItems().stream().filter(profile -> profile.id().equals(id)).findFirst().ifPresent(choice::setValue);
        } finally {
            updating = false;
        }
    }

    private void closeEditor() {
        mode = null;
        editedId = null;
        getChildren().remove(editor);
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
        message.setText(text == null ? "" : text);
        boolean visible = !message.getText().isEmpty();
        if (visible && !getChildren().contains(message)) getChildren().add(message);
        if (!visible) getChildren().remove(message);
    }

    private String label(IndicatorProfile profile) {
        String text = profile.name() + " (" + profile.indicators().size() + ")";
        return isDefault(profile) ? text + " · Standard" : text;
    }

    private boolean isDefault(IndicatorProfile profile) {
        return profiles != null && Objects.equals(profiles.snapshot().defaultId(), profile.id());
    }

    static List<OverlaySpec> overlays(List<IndicatorSpec> specs) {
        return specs.stream().map(IndicatorSpec::toOverlay).toList();
    }
}
