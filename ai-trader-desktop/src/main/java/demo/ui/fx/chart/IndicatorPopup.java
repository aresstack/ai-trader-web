package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.indicator.IndicatorCatalog;
import com.aresstack.aitrader.analysis.indicator.IndicatorParameter;
import com.aresstack.aitrader.analysis.indicator.IndicatorPlacement;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.chart.template.ChartTemplate;
import com.aresstack.aitrader.application.chart.template.ChartTemplates;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.Terms;
import demo.ui.fx.ui.Ui;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Popup;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * One compact popup for all indicators: a search field over the catalogue on top, the active
 * indicators with inline parameter spinners and a remove button below. Every change is reported
 * as the complete list so the chart configuration stays the single source of truth.
 */
public final class IndicatorPopup extends Popup {
    private static final IndicatorSpec VOLUME = IndicatorSpec.of(IndicatorType.VOLUME);
    private final SearchField search = new SearchField("Indikator suchen …");
    private final ListView<IndicatorType> catalogue = new ListView<>();
    private final VBox active = new VBox(4);
    private final Label empty = new Label("Keine Indikatoren aktiv");
    private final List<IndicatorSpec> specs = new ArrayList<>();
    private Consumer<List<IndicatorSpec>> onChange = list -> { };
    private java.util.function.Predicate<IndicatorType> available = type -> true;
    /** The colours in the picture; null for the usual ones. */
    private Function<IndicatorSpec, Color> colours;
    private final VBox content = new VBox(6);
    /** Null where nothing offers templates. */
    private TemplateBar templates;
    /** The indicators as a template gave them, with the colours and tones this popup does not show. */
    private final Map<IndicatorSpec, OverlaySpec> given = new HashMap<>();

    public IndicatorPopup() {
        setAutoHide(true);
        setAutoFix(true);
        content.getStyleClass().addAll("search-popup", "indicator-popup");
        content.setPrefWidth(420);
        content.setPadding(new Insets(8));
        catalogue.setPrefHeight(5 * 30 + 2);
        catalogue.setFixedCellSize(30);
        catalogue.setCellFactory(view -> new ListCell<>() {
            @Override protected void updateItem(IndicatorType item, boolean emptyCell) {
                super.updateItem(item, emptyCell);
                if (emptyCell || item == null) {
                    setGraphic(null);
                    setText(null);
                    setDisable(false);
                    setOpacity(1);
                    return;
                }
                Label name = new Label(item.shortName());
                name.getStyleClass().add("heading");
                name.setMinWidth(72);
                Label description = new Label(item.label());
                description.getStyleClass().add("muted");
                Region grow = new Region();
                HBox.setHgrow(grow, Priority.ALWAYS);
                Label place = new Label(item.fundamental() ? "Kennzahl" : item.placement() == IndicatorPlacement.OVERLAY ? "im Chart" : "unten");
                // A company figure this security does not have is listed, but cannot be chosen.
                boolean offered = available.test(item);
                setDisable(!offered);
                setOpacity(offered ? 1 : 0.4);
                place.getStyleClass().add("caption");
                HBox row = new HBox(8, name, description, grow, place);
                row.setAlignment(Pos.CENTER_LEFT);
                setGraphic(row);
                Terms.explain(this, item.label(), content);
            }
        });
        catalogue.getItems().setAll(IndicatorCatalog.all());
        search.textProperty().addListener((observable, oldValue, value) -> catalogue.getItems().setAll(IndicatorCatalog.search(value)));
        search.textField().setOnAction(event -> {
            IndicatorType first = catalogue.getSelectionModel().getSelectedItem();
            if (first == null && !catalogue.getItems().isEmpty()) first = catalogue.getItems().get(0);
            if (first != null) add(first);
        });
        search.textField().setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DOWN) catalogue.requestFocus();
            if (event.getCode() == KeyCode.ESCAPE) hide();
        });
        catalogue.setOnMouseClicked(event -> {
            IndicatorType selected = catalogue.getSelectionModel().getSelectedItem();
            if (selected != null) add(selected);
            catalogue.getSelectionModel().clearSelection();
        });
        catalogue.setOnKeyPressed(event -> {
            IndicatorType selected = catalogue.getSelectionModel().getSelectedItem();
            if (event.getCode() == KeyCode.ENTER && selected != null) add(selected);
            if (event.getCode() == KeyCode.ESCAPE) hide();
        });
        Label activeTitle = new Label("Aktiv");
        activeTitle.getStyleClass().add("caption");
        empty.getStyleClass().add("muted");
        content.getChildren().addAll(search, catalogue, activeTitle, active);
        getContent().add(content);
        rebuildActive();
    }

    /** Which catalogue entries can be chosen right now; the others are greyed out. Asked whenever the list is drawn. */
    public void setAvailable(java.util.function.Predicate<IndicatorType> test) {
        available = test == null ? type -> true : test;
        catalogue.refresh();
    }

    /** Which colour an indicator has in the picture, where the user can choose it. */
    public void setColours(Function<IndicatorSpec, Color> of) {
        colours = of;
    }

    public void setOnChange(Consumer<List<IndicatorSpec>> handler) {
        onChange = handler == null ? list -> { } : handler;
    }

    /** The row of the chart's templates below the indicators; {@code null} leaves it out. The popup closes it. */
    void setTemplates(TemplateBar row) {
        if (templates != null) {
            templates.close();
            content.getChildren().remove(templates);
        }
        templates = row;
        if (row != null) content.getChildren().add(row);
    }

    /** The chart templates for a picture that has indicators and nothing else to choose: only these are taken from them. */
    public void setTemplates(ChartTemplates all) {
        setTemplates(all == null ? null : new TemplateBar(all, EnumSet.of(ChartTemplate.Part.INDICATORS), new TemplateBar.Chart() {
            @Override public ChartSettings now() {
                return ChartSettings.defaults().withShowVolume(specs.contains(VOLUME)).withOverlays(specs.stream().filter(spec -> !spec.equals(VOLUME))
                        .map(spec -> given.getOrDefault(spec, spec.toOverlay())).toList());
            }

            @Override public void take(ChartSettings settings) {
                List<IndicatorSpec> wanted = new ArrayList<>(settings.showVolume() ? List.of(VOLUME) : List.of());
                given.clear();
                for (OverlaySpec overlay : settings.overlays()) IndicatorSpec.fromOverlay(overlay).filter(spec -> available.test(spec.type())).ifPresent(spec -> {
                    given.put(spec, overlay);
                    if (!overlay.hidden()) wanted.add(spec);
                });
                replaceAll(wanted);
            }
        }));
    }

    /** Stop following the templates; the popup is not used afterwards. */
    public void close() {
        setTemplates((TemplateBar) null);
        hide();
    }

    /** The chart has got other indicators while the popup is open, e.g. those of a template. */
    public void follow(List<IndicatorSpec> current) {
        if (!isShowing() || specs.equals(current)) return;
        specs.clear();
        specs.addAll(current);
        rebuildActive();
    }

    /** Show the current list; the popup never keeps state the chart does not know. */
    public void show(Node anchor, List<IndicatorSpec> current) {
        specs.clear();
        specs.addAll(current);
        rebuildActive();
        if (templates != null) templates.refresh();
        search.setText("");
        catalogue.refresh();
        double height = 5 * 30 + 2 + 60 + Math.max(1, specs.size()) * 34 + (templates != null ? 70 : 0);
        Ui.showUnder(this, anchor, 420, height);
        search.textField().requestFocus();
    }

    private void add(IndicatorType type) {
        if (!available.test(type)) return;
        specs.add(IndicatorSpec.of(type));
        changed();
    }

    /** Replace every indicator at once, as a template does. */
    private void replaceAll(List<IndicatorSpec> replacement) {
        specs.clear();
        specs.addAll(replacement);
        changed();
    }

    private void changed() {
        // The chart first: it knows the colours.
        tell();
        rebuildActive();
    }

    private void tell() {
        onChange.accept(List.copyOf(specs));
        if (templates != null) templates.refresh();
    }

    private void rebuildActive() {
        active.getChildren().clear();
        if (specs.isEmpty()) {
            active.getChildren().add(empty);
            return;
        }
        for (int i = 0; i < specs.size(); i++) active.getChildren().add(row(i));
    }

    private HBox row(int index) {
        IndicatorSpec spec = specs.get(index);
        int before = (int) specs.subList(0, index).stream().filter(other -> other.type() == spec.type()).count();
        Circle dot = new Circle(4, colours == null ? IndicatorColours.of(spec.type(), "value", before) : colours.apply(spec));
        Label name = new Label(spec.type().shortName());
        name.getStyleClass().add("heading");
        name.setMinWidth(Region.USE_PREF_SIZE);
        Terms.explain(name, spec.type().label(), active.getParent());
        HBox row = new HBox(6, dot, name);
        row.setAlignment(Pos.CENTER_LEFT);
        for (IndicatorParameter parameter : spec.type().parameters()) {
            Spinner<Double> spinner = new Spinner<>();
            spinner.setValueFactory(new SpinnerValueFactory.DoubleSpinnerValueFactory(parameter.minimum(),
                    parameter.maximum(), spec.value(parameter.key()), parameter.step()));
            spinner.setEditable(true);
            spinner.setPrefWidth(parameter.integer() ? 68 : 76);
            spinner.setMinHeight(Ui.CONTROL_HEIGHT);
            spinner.setPrefHeight(Ui.CONTROL_HEIGHT);
            spinner.setMaxHeight(Ui.CONTROL_HEIGHT);
            spinner.setTooltip(new Tooltip(parameter.label()));
            spinner.getEditor().setOnAction(event -> spinner.increment(0));
            spinner.valueProperty().addListener((observable, oldValue, value) -> {
                if (value == null || index >= specs.size()) return;
                IndicatorSpec updated = specs.get(index).with(parameter.key(), value);
                if (!updated.equals(specs.get(index))) {
                    specs.set(index, updated);
                    tell();
                }
            });
            row.getChildren().add(spinner);
        }
        Label warmUp = new Label("Vorlauf " + spec.warmUp());
        warmUp.getStyleClass().add("caption");
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        IconButton remove = new IconButton(Icons.CLOSE, "Indikator entfernen");
        remove.setOnAction(event -> {
            if (index < specs.size()) {
                specs.remove(index);
                changed();
            }
        });
        row.getChildren().addAll(warmUp, grow, remove);
        return row;
    }
}
