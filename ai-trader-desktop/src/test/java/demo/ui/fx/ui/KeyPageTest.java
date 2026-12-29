package demo.ui.fx.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Where a key is missing, the link to the provider's key page stands; with the key it is gone. */
class KeyPageTest {
    @Test void aKnownServiceHasItsKeyPageAndALocalOneNeedsNone() {
        assertEquals("https://openrouter.ai/keys", KeyPage.ofService("https://openrouter.ai/api/v1").orElseThrow().address());
        assertEquals("OpenAI", KeyPage.ofService("https://api.openai.com/v1").orElseThrow().provider());
        assertTrue(KeyPage.ofService("http://localhost:11434/v1").isEmpty());
        assertTrue(KeyPage.ofService("https://notopenrouter.ai/v1").isEmpty());
        assertTrue(KeyPage.ofService("kein link").isEmpty());
        assertTrue(KeyPage.ofService(null).isEmpty());
    }
}
