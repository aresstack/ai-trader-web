package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.comdirect.LoginLocatorSettings;
import com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings;
import com.aresstack.aitrader.application.analysts.RatingWeight;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.chart.template.ChartTemplates;
import com.aresstack.aitrader.application.daily.DailyPreferences;
import com.aresstack.aitrader.application.defaults.Defaults;
import com.aresstack.aitrader.application.product.ProductMemory;
import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.shortcut.Shortcuts;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import demo.ui.fx.informer.FinderDefaults;
import demo.ui.fx.notify.NoticeSettings;
import demo.ui.fx.research.evidence.PatternPreferences;
import demo.ui.fx.setup.BackupDesk;
import demo.ui.fx.setup.Restart;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.shell.SearchFieldWidth;
import demo.ui.fx.sound.SoundDevice;
import demo.ui.fx.timeframe.TimeframeSettings;
import demo.ui.fx.ui.TooltipDelay;
import demo.ui.fx.window.SnapSettings;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The pages of AiTrader's settings in the order of their tabs, and what they read and change. A new page is a
 * class derived from {@link SettingsPage}, one line in {@link #create()} and one in {@link SettingsTopic}.
 */
public final class SettingsPages {
    private final BrokerLoginSettings login;
    private final Accesses accesses;
    private final LoginLocatorSettings locators;
    private Defaults defaults;
    private ChartTemplates templates;
    private Shortcuts shortcuts;
    private TraderProfiles trader;
    private BackupDesk backups;
    private NoticeSettings notices;
    private String systemNotices = "";
    private BackgroundModel background;
    private AdvisorChoices advisors;
    private Runnable setUp;
    private Runnable restart = Restart::again;
    private ProductMemory products;
    private RatingWeight ratings;
    private DailyPreferences daily;
    private Supplier<BackgroundModel.Quote> dailyPrice;

    /** @param accesses every login and key the program can use */
    public SettingsPages(BrokerLoginSettings login, Accesses accesses, LoginLocatorSettings locators) {
        this.login = login;
        this.accesses = accesses;
        this.locators = locators;
    }

    /** The venue and chart defaults; without them the chart's venue is shown but not stored. */
    public SettingsPages defaults(Defaults value) {
        defaults = value;
        return this;
    }

    /** The chart templates; without them nothing says what new charts start with. */
    public SettingsPages chartTemplates(ChartTemplates value) {
        templates = value;
        return this;
    }

    /** The key bindings; without them their page is left out. */
    public SettingsPages shortcuts(Shortcuts value) {
        shortcuts = value;
        return this;
    }

    /** What the user trades; without it its page is left out. */
    public SettingsPages trader(TraderProfiles value) {
        trader = value;
        return this;
    }

    /** The backups of the user's data; without them their page is left out. */
    public SettingsPages backups(BackupDesk value) {
        backups = value;
        return this;
    }

    /**
     * How alarms and other notices make themselves heard; without them their page is left out.
     *
     * @param systemProblem why the operating system shows no notices here; empty when it does
     */
    public SettingsPages notices(NoticeSettings value, String systemProblem) {
        notices = value;
        systemNotices = systemProblem == null ? "" : systemProblem;
        return this;
    }

    /** When the user hears of the products they hold; without it the page of the notices says nothing about them. */
    public SettingsPages products(ProductMemory value) {
        products = value;
        return this;
    }

    /** Which ratings of analysts step back behind the others; without it nothing offers that. */
    public SettingsPages ratings(RatingWeight value) {
        ratings = value;
        return this;
    }

    /** What the program asks a language model by itself; without it the advisors' page says nothing about costs. */
    public SettingsPages background(BackgroundModel value) {
        background = value;
        return this;
    }

    /** The advisors' models and voices; without them they cannot be chosen. */
    public SettingsPages advisors(AdvisorChoices value) {
        advisors = value;
        return this;
    }

    /**
     * The daily reports; without them their page is left out.
     *
     * @param price what one report costs at the most when the advisors write it
     */
    public SettingsPages daily(DailyPreferences value, Supplier<BackgroundModel.Quote> price) {
        daily = value;
        dailyPrice = price;
        return this;
    }

    /** @param value goes through the setup once more; without it nothing offers that */
    public SettingsPages setUp(Runnable value) {
        setUp = value;
        return this;
    }

    /** @param value starts the program again, for tests */
    SettingsPages restart(Runnable value) {
        restart = value;
        return this;
    }

    /**
     * The four steps of the setup, in the order one goes through them: everything the program needs from a new user,
     * and nothing else. Whatever costs money or only few people have stays on the settings pages.
     */
    public List<SettingsPage> steps() {
        List<SettingsPage> steps = new ArrayList<>(List.of(new LoginStep(login, accesses), new DataStep(accesses)));
        if (advisors != null) steps.add(new AdvisorsStep(advisors, accesses));
        if (trader != null) steps.add(new TraderPage(trader, true));
        return steps;
    }

    /** New pages with the values that hold now. */
    public List<SettingsPage> create() {
        List<SettingsPage> pages = new ArrayList<>(List.of(
                new GeneralPage(SearchFieldWidth.get(), TooltipDelay.get(), setUp),
                new AppearancePage(SnapSettings.get(), restart),
                new ChartPage(templates, TimeframeSettings.get()),
                new PatternsPage(PatternPreferences.get()),
                new VenuePage(defaults)));
        if (trader != null) pages.add(new TraderPage(trader));
        pages.addAll(List.of(
                new ResearchPage(login, ratings, FinderDefaults.get()),
                new SoundPage(SoundDevice.get())));
        if (notices != null) pages.add(new NoticesPage(notices, systemNotices, products));
        pages.add(new AdvisorsPage(background, advisors, accesses));
        if (daily != null) pages.add(new ReportsPage(daily, dailyPrice));
        if (shortcuts != null) pages.add(new ShortcutsPage(shortcuts));
        pages.add(new AccessPage(accesses));
        pages.add(new LoginPage(login, accesses, locators));
        if (backups != null) pages.add(new BackupPage(backups));
        return pages;
    }

    /**
     * The same pages for the search in the title bar, without building them.
     *
     * @param open brings the page with this id on screen
     */
    public List<ProgramEntry> entries(Consumer<String> open) {
        return SettingsTopic.ALL.stream().filter(topic -> switch (topic.page()) {
            case "trader" -> trader != null;
            case "notices" -> notices != null;
            case "daily" -> daily != null;
            case "shortcuts" -> shortcuts != null;
            case "backup" -> backups != null;
            default -> true;
        }).map(topic -> topic.entry(open)).toList();
    }
}
