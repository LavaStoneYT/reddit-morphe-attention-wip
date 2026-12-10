package app.morphe.extension.reddit.trigger;

import static org.junit.Assert.*;
import org.junit.Test;

/** Reddit-relevant non-explicit fixtures; these do not prove overall classifier accuracy. */
public class RedditBenignLexiconTest {
    @Test public void ageGenderTagsAndBenignMedicalExamplesRemainClear() {
        TriggerLexicon list = TriggerLexicon.bundled();
        for (String text : new String[]{"(F25) Looking for local hiking advice.", "My friend (M32) enjoys cooking.",
                "Essex train timetable", "aircraft cockpit controls", "breast cancer screening"}) {
            assertFalse("benign fixture matched: " + text, list.hides(text));
        }
    }
}
