package demo.ui.fx.research.finder;

import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderField.Type;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The provider's form in lines: what belongs together stands together, and what is set is said in a few words. */
class FormLineTest {
    private static final List<FinderOption> TERMS = List.of(new FinderOption("Range_NOW", "jetzt"), new FinderOption("Range_3M", "3 Monate"),
            new FinderOption("Range_1Y", "1 Jahr"), new FinderOption("Range_ENDLESS", "endlos"), new FinderOption("Range_CHOOSE_DATE", "Eigener Zeitraum"));
    private static final FinderForm FORM = new FinderForm(FinderKind.WARRANTS, "", List.of(), List.of(
            field("LAYOUT", "Layout", Type.HIDDEN, List.of(), "", "", "wide"),
            field("ID_NOTATION_UNDERLYING", "Basiswert", Type.UNDERLYING, List.of(), "", "", ""),
            field("PREDEFINED_UNDERLYING", "Vordefinierter Basiswert", Type.CHOICE, List.of(new FinderOption("", "--"), new FinderOption("20735", "DAX")), "", "", ""),
            field("STRIKE_ABS", "Basispreis", Type.RANGE, List.of(), "", "", ""),
            field("KNOCKOUT_EQ_STRIKE", "Knock-Out = Basispreis", Type.FLAG, List.of(), "", "", ""),
            field("DATE_TIME_MATURITY_FROM", "Restlaufzeit von", Type.CHOICE, TERMS, "", "", "Range_NOW"),
            field("DATE_TIME_MATURITY_FROM_CAL", "Eigener Zeitraum von", Type.DATE, List.of(), "", "", ""),
            field("DATE_TIME_MATURITY_TO", "Restlaufzeit bis", Type.CHOICE, TERMS, "", "", "Range_ENDLESS"),
            field("DATE_TIME_MATURITY_TO_CAL", "Eigener Zeitraum bis", Type.DATE, List.of(), "", "", ""),
            field("ID_GROUP_ISSUER", "Emittent", Type.CHOICE, List.of(new FinderOption("", "--"), new FinderOption("17", "Demo Bank (190.713)")), "", "", ""),
            field("SPREAD_ASK_PCT_VALUE", "Spread", Type.NUMBER, List.of(new FinderOption("gt", ">"), new FinderOption("lt", "<")), "%", "Mehr Kriterien", "lt"),
            field("SEARCH_VALUE", "Volltextsuche", Type.TEXT, List.of(), "", "Mehr Kriterien", "")), Instant.EPOCH, "Demo", "");

    private static FinderField field(String name, String label, Type type, List<FinderOption> options, String unit, String group, String preset) {
        return new FinderField(name, label, type, options, unit, group, preset);
    }

    private static List<String> names(boolean aboutShare) {
        return FormLine.of(FORM, aboutShare).stream().map(FormLine::name).toList();
    }

    @Test void fromAndToAreOneLineAndNothingIsAskedThatTheWindowKnows() {
        assertEquals(List.of("Basispreis", "Knock-Out = Basispreis", "Restlaufzeit", "Fällig", "Emittent", "Spread", "Text im Namen"), names(true));
        assertEquals("Vordefinierter Basiswert", names(false).getFirst(), "without a share the provider's own list helps");
        List<FormLine> lines = FormLine.of(FORM, true);
        assertEquals(List.of("DATE_TIME_MATURITY_FROM", "DATE_TIME_MATURITY_TO"), lines.get(2).fields().stream().map(FinderField::name).toList());
        assertEquals(List.of("DATE_TIME_MATURITY_FROM_CAL", "DATE_TIME_MATURITY_TO_CAL"), lines.get(3).fields().stream().map(FinderField::name).toList());
        assertFalse(lines.get(4).more());
        assertTrue(lines.get(5).more());
    }

    @Test void theUntouchedFormSendsItsPresetsAndSaysNothing() {
        List<FormLine> lines = FormLine.of(FORM, true);
        Map<String, String> presets = FormLine.presets(lines);
        assertEquals(Map.of("DATE_TIME_MATURITY_FROM", "Range_NOW", "DATE_TIME_MATURITY_TO", "Range_ENDLESS"), presets);
        assertEquals("", says(presets));
    }

    @Test void whatIsSetIsSaidInAFewWords() {
        assertEquals("Basispreis 200–250", says(Map.of("STRIKE_ABS_FROM", "200", "STRIKE_ABS_TO", "250")));
        assertEquals("Basispreis ab 200", says(Map.of("STRIKE_ABS_FROM", "200")));
        assertEquals("3 Monate bis 1 Jahr", says(Map.of("DATE_TIME_MATURITY_FROM", "Range_3M", "DATE_TIME_MATURITY_TO", "Range_1Y")));
        assertEquals("bis 1 Jahr", says(Map.of("DATE_TIME_MATURITY_FROM", "Range_NOW", "DATE_TIME_MATURITY_TO", "Range_1Y")));
        assertEquals("Fällig ab 01.06.2026", says(Map.of("DATE_TIME_MATURITY_FROM", "Range_CHOOSE_DATE", "DATE_TIME_MATURITY_FROM_CAL", "01.06.2026")), "the date says it, not that there is one");
        assertEquals("Knock-Out = Basispreis, Demo Bank, Spread < 1,5 %, „Quanto“", says(Map.of("KNOCKOUT_EQ_STRIKE", "true", "ID_GROUP_ISSUER", "17",
                "SPREAD_ASK_PCT_COMPARATOR", "lt", "SPREAD_ASK_PCT_VALUE", "1,5", "SEARCH_VALUE", "Quanto")));
    }

    @Test void aDateBelongsToItsChoice() {
        FinderField from = FORM.field("DATE_TIME_MATURITY_FROM").orElseThrow(), day = FORM.field("DATE_TIME_MATURITY_FROM_CAL").orElseThrow();
        assertEquals(from.name(), FormLine.choiceBeside(day));
        assertEquals(day.name(), FormLine.dateBeside(from));
        assertEquals("Range_CHOOSE_DATE", FormLine.own(from).orElseThrow().value());
        assertEquals("", FormLine.choiceBeside(from));
    }

    private static String says(Map<String, String> values) {
        return String.join(", ", FormLine.of(FORM, true).stream().map(line -> line.says(values)).filter(text -> !text.isEmpty()).toList());
    }
}
