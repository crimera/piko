package app.morphe.extension.newx.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Locale;

public class MoreProfileInfoTest {
    private Locale previous;

    @Before
    public void useEnglish() {
        previous = Locale.getDefault();
        Locale.setDefault(Locale.US);
    }

    @After
    public void restoreLocale() {
        Locale.setDefault(previous);
    }

    @Test
    public void groupsDigits() {
        assertEquals("1,234,567", MoreProfileInfo.formatCount(1234567L));
        assertEquals("12", MoreProfileInfo.formatCount(12));
    }

    @Test
    public void leavesOutMissingAndEmptyCounts() {
        assertNull(MoreProfileInfo.formatCount(null));
        assertNull(MoreProfileInfo.formatCount(0L));
        assertNull(MoreProfileInfo.formatCount(-1));
    }
}
