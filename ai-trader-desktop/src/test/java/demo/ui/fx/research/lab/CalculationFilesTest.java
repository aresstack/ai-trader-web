package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.python.Calculation;
import com.aresstack.aitrader.application.python.PythonReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CalculationFilesTest {
    private static final Instant AT = Instant.parse("2026-03-04T15:20:00Z");

    @TempDir Path home;

    @Test void aCalculationIsTheSameAfterARestart() {
        PythonReport.Table table = new PythonReport.Table("Übersicht", List.of(new PythonReport.Column("Wert", PythonReport.Kind.TEXT, 0),
                new PythonReport.Column("Kurs", PythonReport.Kind.NUMBER, 2), new PythonReport.Column("Stück", PythonReport.Kind.NUMBER, 0),
                new PythonReport.Column("gestiegen", PythonReport.Kind.FLAG, 0), new PythonReport.Column("Tag", PythonReport.Kind.TIME, 0)),
                List.of(Arrays.asList("Börse & Söhne", 12.5, 3L, true, "04.03.2026"), Arrays.asList(null, null, 10_000_000_000L, false, null)), 1, 4, 2);
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0, 1, 2, (byte) 0xFF};
        Calculation kept = new Calculation(7, "Was schwankt?", "print('ä')\nshow(table)", "Berater", AT,
                new PythonReport(PythonReport.End.ERROR, "KeyError: 'x'", List.of("Zeile 2: show(table)"),
                        List.of(new PythonReport.Text("ä\n"), table, new PythonReport.Picture("Kurse", "x: Tag", png)),
                        List.of("RuntimeWarning: x"), List.of("Kurse bis 04.03.2026"), 1.25, true));
        new CalculationFiles(home.resolve("lab")).save(kept);

        List<Calculation> read = new CalculationFiles(home.resolve("lab")).load();
        assertEquals(1, read.size());
        Calculation again = read.get(0);
        assertEquals(List.of(7, "Was schwankt?", "print('ä')\nshow(table)", "Berater", AT), List.of(again.number(), again.title(), again.code(), again.by(), again.at()));
        PythonReport report = again.report();
        assertEquals(List.of(PythonReport.End.ERROR, "KeyError: 'x'", 1.25, true), List.of(report.end(), report.error(), report.seconds(), report.cut()));
        assertEquals(List.of(List.of("Zeile 2: show(table)"), List.of("RuntimeWarning: x"), List.of("Kurse bis 04.03.2026")), List.of(report.place(), report.notes(), report.origins()));
        assertEquals(List.of(new PythonReport.Text("ä\n"), table), report.parts().subList(0, 2), "whole numbers stay whole, missing entries stay missing");
        PythonReport.Picture picture = (PythonReport.Picture) report.parts().get(2);
        assertEquals("Kurse x: Tag", picture.title() + " " + picture.about());
        assertArrayEquals(png, picture.png());
    }

    @Test void aDamagedFileCostsOnlyItself() throws Exception {
        CalculationFiles files = new CalculationFiles(home);
        files.save(calculation(1));
        files.save(calculation(2));
        Files.writeString(home.resolve("2.json"), "{ half of i");
        Files.writeString(home.resolve("notes.txt"), "not ours");
        assertEquals(List.of(1), files.load().stream().map(Calculation::number).toList());
    }

    @Test void whatIsDeletedLeavesNothingBehind() throws Exception {
        CalculationFiles files = new CalculationFiles(home);
        files.save(calculation(1));
        files.save(calculation(1));
        files.save(calculation(2));
        files.delete(1);
        assertEquals(List.of(2), files.load().stream().map(Calculation::number).toList());
        try (var left = Files.list(home)) {
            assertTrue(left.noneMatch(file -> file.getFileName().toString().startsWith("1.")), "not even a copy");
        }
    }

    @Test void withoutAFolderThereIsNothing() {
        assertEquals(List.of(), new CalculationFiles(home.resolve("missing")).load());
    }

    private static Calculation calculation(int number) {
        return new Calculation(number, "Nummer " + number, "1", "", AT, new PythonReport(PythonReport.End.OK, "", List.of(), List.of(), List.of(), List.of(), 0, false));
    }
}
