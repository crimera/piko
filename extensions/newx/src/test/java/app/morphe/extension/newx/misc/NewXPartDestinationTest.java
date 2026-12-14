package app.morphe.extension.newx.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

public final class NewXPartDestinationTest {
    @Test
    public void partFileNameRetainsOriginalNameAndEndsWithPartSuffix() {
        assertEquals("clip.mp4.token.part", NewXPartDestination.partFileName("clip.mp4", "token"));
    }

    @Test
    public void partFileNameFitsSafNameLimitWithoutSplittingUnicode() {
        String fileName = "🌿".repeat(80) + ".mp4";
        String partName = NewXPartDestination.partFileName(fileName, "token");
        assertTrue(partName.endsWith(".token.part"));
        assertTrue(partName.getBytes(StandardCharsets.UTF_8).length <= 255);
        assertFalse(partName.contains("\uFFFD"));
    }
}
