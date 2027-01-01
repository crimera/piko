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

    private static final class Chain {
        final Object outer;
        final Object inner;
        Chain(Object outer, Object inner) {
            this.outer = outer;
            this.inner = inner;
        }
    }

    @Test public void findsTheOneElementAddedToTheInput() throws Exception {
        Object input = new Object();
        Object layer = new Object();
        assertSame(layer, CompactGlassBar.addedElement(input, new Chain(input, layer)));
    }

    @Test public void rejectsAnythingElseThanOneAddedElement() throws Exception {
        Object input = new Object();
        assertNull(CompactGlassBar.addedElement(input, input));
        assertNull(CompactGlassBar.addedElement(input, null));
        assertNull(CompactGlassBar.addedElement(input, new Chain(new Object(), new Object())));
        assertNull(CompactGlassBar.addedElement(input, new Chain(new Chain(input, new Object()), new Object())));
    }

    @Test public void acceptsOnlyTheCompactLayer() {
        assertTrue(CompactGlassBar.isCompactLayer("GraphicsLayerElement(scaleX=0.8, scaleY=0.8, alpha=1.0)"));
        assertFalse(CompactGlassBar.isCompactLayer("GraphicsLayerElement(scaleX=0.8, scaleY=1.0, alpha=1.0)"));
        assertFalse(CompactGlassBar.isCompactLayer("PaddingElement(start=0.8)"));
    }
}
