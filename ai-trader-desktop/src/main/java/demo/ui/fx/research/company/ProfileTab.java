package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.CompanyFacts;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.research.news.MarketIntelUi;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/** What the company does, how large it is, who owns it and who runs it. */
final class ProfileTab extends TabContent {
    /** From this width on the people and owners stand beside the portrait. */
    private static final double BESIDE = 640;

    /** A heading with something below it; away while there is nothing. */
    private static final class Section extends VBox {
        Section(String title, String explanation, Node content) {
            super(5, Bits.tip(Bits.text(title, "part-title"), explanation), content);
        }
    }

    /** Parts of a whole below each other, each with a bar as long as its part. */
    private static final class Parts extends FoldList<CompanyFacts.Share> {
        private static final class Rows implements Look<CompanyFacts.Share> {
            private final ColumnPlan plan = new ColumnPlan(ColumnPlan.Column.words(0, 90, 260), ColumnPlan.Column.words(1, 40, 200), ColumnPlan.Column.numbers(0, 40, 60));

            @Override public Object key(CompanyFacts.Share share) {
                return share.name();
            }

            @Override public Region line(CompanyFacts.Share share) {
                return new Line(plan, 23, cells(share));
            }

            @Override public void fill(Region line, CompanyFacts.Share share) {
                ((Line) line).cells(List.of(cells(share)));
            }

            private static Node[] cells(CompanyFacts.Share share) {
                Label name = Bits.text(share.name(), "list-name");
                Bits.tip(name, share.name());
                String percent = share.percent() == null ? "–" : percent(share);
                return new Node[]{name, new PartBar(share.percent() == null ? 0 : share.percent().doubleValue() / 100), Bits.whole(percent, share.percent() == null ? "missing" : "list-figure")};
            }

            @Override public boolean opens(CompanyFacts.Share share) {
                return false;
            }

            @Override public String style(CompanyFacts.Share share) {
                return "plain";
            }

            @Override public Region details(CompanyFacts.Share share) {
                return new Region();
            }

            @Override public void fit(double width, List<Region> lines) {
                plan.measure(lines.stream().map(Line.class::cast).toList());
                plan.fit(width);
            }
        }

        Parts() {
            super(new Rows());
            setFocusTraversable(false);
        }
    }

    /** A thin bar as long as a part of the whole. */
    private static final class PartBar extends Region {
        private final Region track = new Region(), part = new Region();
        private final double share;

        PartBar(double share) {
            this.share = Math.max(0, Math.min(1, share));
            getStyleClass().add("part-bar");
            track.getStyleClass().add("track");
            part.getStyleClass().add("part-share");
            getChildren().addAll(track, part);
            setMinSize(30, 6);
            // It takes what the names leave.
            setPrefSize(40, 6);
            setMaxSize(Double.MAX_VALUE, 6);
        }

        @Override protected void layoutChildren() {
            track.resizeRelocate(0, 0, getWidth(), getHeight());
            part.setVisible(share > 0);
            part.resizeRelocate(0, 0, Math.max(getHeight(), snapSizeX(getWidth() * share)), getHeight());
        }
    }

    private final Label portrait = Bits.wrapped("", "portrait");
    private final Label story = Bits.wrapped("", "story");
    private final Label author = Bits.wrapped("", "small");
    private final Pairs facts = new Pairs(), contact = new Pairs();
    private final Parts owned = new Parts(), owning = new Parts();
    private final Hyperlink website = new Hyperlink();
    private final VBox board = new VBox(3), watch = new VBox(3);
    private final Section reach = new Section("Kontakt", "", contact),
            owners = new Section("Wem die Firma gehört", "Streubesitz heißt der Teil, der keinem großen Eigentümer gehört, sondern an der Börse gehandelt wird.", owned),
            managers = new Section("Vorstand", "Die Menschen, die die Firma führen.", board),
            supervisors = new Section("Aufsichtsrat", "Er wählt den Vorstand aus und schaut ihm auf die Finger.", watch),
            holdings = new Section("Beteiligungen an anderen Firmen", "", owning);
    private final VBox left = new VBox(14, new VBox(6, portrait, story, author), facts, reach), right = new VBox(16, owners, managers, supervisors, holdings);
    private final ScrollPane root = sheet(new Beside(BESIDE, 0.54, 28, left, right));

    ProfileTab(CompanyPage page) {
        super(CompanyTab.PROFILE, page);
        root.setId("company-profile");
        root.getContent().getStyleClass().add("tab-page");
        website.setMinWidth(0);
        website.getStyleClass().add("website");
    }

    @Override Region node() {
        return root;
    }

    @Override boolean show(CompanyAnswers answers) {
        CompanyFacts known = answers.facts();
        if (known.isEmpty()) return false;
        said(portrait, known.portrait());
        said(story, known.story());
        said(author, known.author().isEmpty() ? "" : "Text: " + known.author());
        facts.show(known.facts());
        Bits.show(facts, !known.facts().isEmpty());
        website.setText(known.website().replaceFirst("(?i)^https?://", ""));
        website.setOnAction(event -> MarketIntelUi.browse(known.website()));
        contact.show(known.contact(), known.website().isEmpty() ? new Node[0] : new Node[]{website});
        Bits.show(reach, !known.contact().isEmpty() || !known.website().isEmpty());
        owned.show(distinct(known.owners()));
        Bits.show(owners, !known.owners().isEmpty());
        people(board, known.management());
        Bits.show(managers, !known.management().isEmpty());
        people(watch, known.supervisors());
        Bits.show(supervisors, !known.supervisors().isEmpty());
        owning.show(distinct(known.holdings()));
        Bits.show(holdings, !known.holdings().isEmpty());
        Bits.show(right, !known.owners().isEmpty() || !known.management().isEmpty() || !known.supervisors().isEmpty() || !known.holdings().isEmpty());
        return true;
    }

    private static void said(Label label, String text) {
        label.setText(text);
        Bits.show(label, !text.isEmpty());
    }

    /** A provider may name the same owner twice; the rows are told apart by their names. */
    private static List<CompanyFacts.Share> distinct(List<CompanyFacts.Share> shares) {
        List<CompanyFacts.Share> all = new ArrayList<>();
        for (CompanyFacts.Share share : shares) if (all.stream().noneMatch(one -> one.name().equals(share.name()))) all.add(share);
        return all;
    }

    /** The role stands behind the name where there is room, else below it. */
    private static void people(VBox box, List<CompanyFacts.Person> people) {
        if (people.equals(box.getUserData())) return;
        box.setUserData(people);
        box.getChildren().setAll(people.stream().map(person -> {
            FlowPane line = new FlowPane(8, 0, Bits.text(person.name()));
            if (!person.role().isEmpty()) line.getChildren().add(Bits.text(person.role(), "small"));
            return line;
        }).toList());
    }

    @Override List<Mark> marks(CompanyAnswers answers) {
        CompanyFacts known = answers.facts();
        List<Mark> marks = new ArrayList<>();
        if (!known.portrait().isEmpty()) marks.add(mark("Was die Firma macht", known.portrait(), portrait));
        known.facts().forEach(fact -> marks.add(new Mark(fact.name(), fact.name() + ": " + fact.value(), () -> facts.value(fact.name()).map(Mark::spot))));
        known.contact().forEach(fact -> marks.add(new Mark(fact.name(), fact.name() + ": " + fact.value(), () -> contact.value(fact.name()).map(Mark::spot))));
        shares(marks, "Wem die Firma gehört", known.owners(), owners);
        people(marks, "Vorstand", known.management(), managers);
        people(marks, "Aufsichtsrat", known.supervisors(), supervisors);
        shares(marks, "Beteiligungen an anderen Firmen", known.holdings(), holdings);
        return marks;
    }

    private static Mark mark(String id, String text, Region part) {
        return new Mark(id, text, () -> {
            reveal(part);
            return Optional.of(Mark.spot(part));
        });
    }

    private static void shares(List<Mark> marks, String title, List<CompanyFacts.Share> shares, Region part) {
        if (!shares.isEmpty()) marks.add(mark(title, title + ": " + shares.stream().map(share -> share.name() + (share.percent() == null ? "" : " " + percent(share)))
                .collect(Collectors.joining(", ")), part));
    }

    private static void people(List<Mark> marks, String title, List<CompanyFacts.Person> people, Region part) {
        if (!people.isEmpty()) marks.add(mark(title, title + ": " + people.stream().map(person -> person.name() + (person.role().isEmpty() ? "" : " (" + person.role() + ")"))
                .collect(Collectors.joining(", ")), part));
    }

    private static String percent(CompanyFacts.Share share) {
        return BriefingText.number(share.percent(), share.percent().doubleValue() >= 20 ? 0 : 1) + " %";
    }

    @Override String what() {
        return "Angaben zur Firma";
    }

    @Override String none(CompanyAnswers answers) {
        return "Zu dieser Firma ist nichts bekannt.";
    }

    @Override BriefingFacts.Part<?> part() {
        return BriefingFacts.COMPANY;
    }

    @Override Origin origin(CompanyAnswers answers) {
        return answers.figuresFrom();
    }
}
