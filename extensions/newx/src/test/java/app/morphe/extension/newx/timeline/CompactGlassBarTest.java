package app.morphe.extension.newx.timeline;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CompactGlassBarTest {
    @Test public void passesMissingModifierThrough() {
        assertNull(CompactGlassBar.compact(null));
    }

    @Test public void leavesTheModifierAloneUntilSettingsLoad() {
        Object modifier = new Object();
        assertSame(modifier, CompactGlassBar.compact(modifier));
    }

    @Test public void acceptsOneMoreLayerWithTheCompactScale() {
        assertTrue(CompactGlassBar.addedScale("[a, b]", "[a, b, Layer(scaleX=0.8, scaleY=0.8, alpha=1.0)]"));
    }

    @Test public void rejectsAnUnchangedOrDifferentScale() {
        String stock = "[Layer(scaleX=0.8, scaleY=0.8, alpha=1.0)]";
        assertFalse(CompactGlassBar.addedScale(stock, stock));
        assertFalse(CompactGlassBar.addedScale("a", "[a, Layer(scaleX=0.8, scaleY=1.0, alpha=1.0)]"));
        assertFalse(CompactGlassBar.addedScale("a", "[a, Padding(start=0.8)]"));
    }
}
