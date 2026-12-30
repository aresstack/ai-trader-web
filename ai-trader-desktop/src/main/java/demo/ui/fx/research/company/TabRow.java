package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.workspace.CompanyTab;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;

/** The tabs of the window. They move closer together when it becomes narrow; where their names do not fit beside each other, one menu takes their place. */
final class TabRow extends Region {
    private static final double HEIGHT = 30, WIDE = 13, TIGHT = 5, SIDE = 5;

    private final Map<CompanyTab, ToggleButton> buttons = new EnumMap<>(CompanyTab.class);
    /** Behind the buttons, because a button that cannot be pressed shows no tooltip. */
    private final Map<CompanyTab, Region> grounds = new EnumMap<>(CompanyTab.class);
    private final Map<CompanyTab, Tooltip> reasons = new EnumMap<>(CompanyTab.class);
    private final ChoiceMenu<CompanyTab> menu = new ChoiceMenu<>("Reiter");
    private CompanyTab shown;

    TabRow(Consumer<CompanyTab> chosen) {
        getStyleClass().add("tab-row");
        ToggleGroup group = AdvisorMay.name(new ToggleGroup(), "Reiter");
        for (CompanyTab tab : CompanyTab.values()) {
            ToggleButton button = new ToggleButton(tab.label());
            button.setId("tab-" + tab.name().toLowerCase(java.util.Locale.ROOT));
            button.getStyleClass().add("tab-name");
            button.setToggleGroup(group);
            button.setMinWidth(0);
            button.setOnAction(event -> {
                // One tab is always in front.
                button.setSelected(true);
                if (tab != shown) chosen.accept(tab);
            });
            Region ground = new Region();
            buttons.put(tab, button);
            grounds.put(tab, ground);
            menu.add(tab, tab.label());
        }
        menu.setId("company-tabs");
        menu.setOnChosen(tab -> {
            if (tab != shown) chosen.accept(tab);
        });
        getChildren().addAll(grounds.values());
        getChildren().addAll(buttons.values());
        getChildren().add(menu);
    }

    /**
     * @param tab  the one in front
     * @param gone why a tab has nothing for this security, for each that cannot be chosen
     */
    void show(CompanyTab tab, Map<CompanyTab, String> gone) {
        shown = tab;
        buttons.get(tab).setSelected(true);
        for (CompanyTab each : CompanyTab.values()) {
            String reason = gone.getOrDefault(each, "");
            buttons.get(each).setDisable(!reason.isEmpty());
            Tooltip old = reasons.remove(each);
            if (old != null) Tooltip.uninstall(grounds.get(each), old);
            if (reason.isEmpty()) continue;
            Tooltip tip = Bits.tooltip(reason);
            Tooltip.install(grounds.get(each), tip);
            reasons.put(each, tip);
        }
        for (CompanyTab each : CompanyTab.values()) menu.setAvailable(each, !gone.containsKey(each), each.label(), gone.isEmpty() ? "" : "nur bei Aktien");
        menu.setWanted(tab);
    }

    CompanyTab shown() {
        return shown;
    }

    ToggleButton button(CompanyTab tab) {
        return buttons.get(tab);
    }

    @Override protected double computePrefHeight(double width) {
        return snappedTopInset() + HEIGHT + snappedBottomInset();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset() + SIDE, top = snappedTopInset(), room = getWidth() - left - snappedRightInset() - SIDE;
        double names = buttons.values().stream().mapToDouble(button -> Math.ceil(button.prefWidth(-1))).sum();
        double beside = Math.min(WIDE, Math.floor((room - names) / (2 * buttons.size())));
        boolean fits = beside >= TIGHT;
        menu.setVisible(!fits);
        menu.resizeRelocate(left + 2, top + (HEIGHT - menu.prefHeight(-1)) / 2, Math.min(room, Math.ceil(menu.prefWidth(-1))), menu.prefHeight(-1));
        double x = left;
        for (CompanyTab tab : CompanyTab.values()) {
            ToggleButton button = buttons.get(tab);
            button.setVisible(fits);
            grounds.get(tab).setVisible(fits);
            if (!fits) continue;
            double width = Math.ceil(button.prefWidth(-1)) + 2 * beside;
            button.resizeRelocate(x, top, width, HEIGHT);
            grounds.get(tab).resizeRelocate(x, top, width, HEIGHT);
            x += width;
        }
    }
}
