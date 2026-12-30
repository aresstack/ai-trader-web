package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.analysis.evidence.SignalCatalog;
import com.aresstack.aitrader.analysis.evidence.SignalTerms;
import com.aresstack.aitrader.application.school.SchoolLibrary;
import demo.ui.fx.research.school.SchoolFiles;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** "Was ist das?" at a measured signal leads to an entry of the glossary that is really there. */
class SignalTermsTest {
    @Test void theGlossaryExplainsWhatEverySignalIsAbout() {
        SchoolLibrary library = SchoolFiles.bundled().content().library();
        List<String> unknown = SignalCatalog.standard().subjects().stream().filter(signal -> library.term(SignalTerms.of(signal)).isEmpty())
                .map(signal -> signal.label() + ": " + SignalTerms.of(signal)).toList();
        assertEquals(List.of(), unknown);
    }
}
