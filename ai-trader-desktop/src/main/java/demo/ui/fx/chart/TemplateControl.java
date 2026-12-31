package demo.ui.fx.chart;

import com.aresstack.aitrader.application.chart.template.ChartTemplate;
import com.aresstack.aitrader.application.chart.template.ChartTemplate.Part;
import com.aresstack.aitrader.application.chart.template.ChartTemplates;
import com.aresstack.aitrader.application.chart.template.ChartedKind;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.ui.Ui;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The templates of one chart: how it looks under a name, applied to other charts with one click. They stand in the settings of
 * the chart, and once more among its indicators, where the same row chooses and saves them.
 */
public final class TemplateControl implements AutoCloseable {
    /** What the user calls it, in menus and for advisors. */
    public static final String NAME = "Vorlage";
    private static final System.Logger LOG = System.getLogger(TemplateControl.class.getName());
    private static final double WIDTH = 380;

    private final ChartTemplates templates;
    private final TemplateBar.Chart chart;
    private final Supplier<ChartedKind> kind;
    /** Built anew each time it opens; null before that. */
    private TemplateBar alone;
    private final Popup popup = new Popup();

    /** @param kind what the chart's window shows; null while it shows nothing */
    public TemplateControl(ChartTemplates templates, TemplateBar.Chart chart, Supplier<ChartedKind> kind) {
        this.templates = templates;
        this.chart = chart;
        this.kind = kind;
        popup.setAutoHide(true);
        popup.setAutoFix(true);
    }

    /** Puts the same row among the indicators of the chart; the popup closes it with itself. */
    public void among(IndicatorPopup popup) {
        popup.setTemplates(new TemplateBar(templates, EnumSet.allOf(Part.class), chart));
    }

    /**
     * @param anchor where the row for saving and looking after them opens
     */
    public Menu menu(Node anchor) {
        Menu menu = new Menu(NAME);
        menu.setId("chart-template-menu");
        ChartTemplate shown = shown().orElse(null);
        ToggleGroup one = new ToggleGroup();
        for (ChartTemplate template : listed()) {
            RadioMenuItem item = new RadioMenuItem(template.name());
            item.setToggleGroup(one);
            item.setSelected(template.equals(shown));
            item.setOnAction(event -> chart.take(template.applyTo(chart.now())));
            menu.getItems().add(MenuTips.tip(item, TemplateText.of(template)));
        }
        menu.getItems().add(new SeparatorMenuItem());
        ChartedKind of = kind.get();
        if (of != null) {
            CheckMenuItem start = TemplateBar.start(templates, shown, of, "Vorgabe für " + of.label());
            start.setId("chart-template-start");
            menu.getItems().add(MenuTips.tip(start, "Neue Charts für " + of.label() + " beginnen so. Ein offener Chart nimmt sie, wenn er von einer "
                    + "anderen Art von Wertpapier hierher wechselt."));
        }
        // In the multi-timeframe view the chart whose look this is about is out of sight.
        boolean seen = Ui.inSight(anchor);
        MenuItem save = new MenuItem("Als Vorlage speichern …");
        save.setId("chart-template-create");
        save.setDisable(!seen);
        save.setOnAction(event -> open(anchor).create());
        MenuItem manage = new MenuItem("Vorlagen verwalten …");
        manage.setId("chart-template-manage");
        manage.setDisable(!seen);
        manage.setOnAction(event -> open(anchor));
        menu.getItems().addAll(save, manage);
        return menu;
    }

    /** Without the user's own where they cannot be read; the row for looking after them says why. */
    private List<ChartTemplate> listed() {
        List<ChartTemplate> all = new ArrayList<>(List.of(ChartTemplate.STANDARD));
        try {
            all.addAll(templates.all());
        } catch (RuntimeException unreadable) {
            LOG.log(System.Logger.Level.WARNING, "The chart templates cannot be read", unreadable);
        }
        return all;
    }

    /** The template the chart looks like. */
    private Optional<ChartTemplate> shown() {
        ChartSettings now = chart.now();
        return listed().stream().filter(template -> template.matches(now)).findFirst();
    }

    private TemplateBar open(Node anchor) {
        if (alone != null) alone.close();
        alone = new TemplateBar(templates, EnumSet.allOf(Part.class), chart);
        VBox box = new VBox(alone);
        box.getStyleClass().add("search-popup");
        box.setPadding(new Insets(8));
        box.setPrefWidth(WIDTH);
        popup.getContent().setAll(box);
        Ui.showUnder(popup, anchor, WIDTH, 130);
        return alone;
    }

    /** The templates as a choice, for whoever sets one without the mouse. */
    public List<Presentable.Choice> choices(String settings) {
        List<ChartTemplate> all = listed();
        return List.of(new Presentable.Choice(NAME, shown().map(ChartTemplate::name).orElse(""), all.stream().map(ChartTemplate::name).toList(),
                wanted -> all.stream().filter(template -> template.name().equals(wanted)).findFirst().ifPresent(template -> chart.take(template.applyTo(chart.now()))),
                settings + " > " + NAME));
    }

    @Override public void close() {
        if (alone != null) alone.close();
        popup.hide();
    }
}
