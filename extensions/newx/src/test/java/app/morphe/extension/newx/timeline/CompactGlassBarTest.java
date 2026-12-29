package app.morphe.extension.newx.timeline;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public class CompactGlassBarTest {
    @Test public void passesMissingModifierThrough() {
        assertNull(CompactGlassBar.compact(null));
    }

    @Test public void leavesTheModifierAloneUntilSettingsLoad() {
        Object modifier = new Object();
        assertSame(modifier, CompactGlassBar.compact(modifier));
    }
}
