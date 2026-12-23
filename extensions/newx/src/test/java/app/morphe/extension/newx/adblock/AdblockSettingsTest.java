package app.morphe.extension.newx.adblock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AdblockSettingsTest {
    private static final String CUSTOM_URL = "https://lists.example/mine.txt";

    private final FakePersistence persistence = new FakePersistence();
    private final AdblockSettings settings = new AdblockSettings(persistence);

    @Test
    public void listChoicesSurviveARestart() {
        FilterList enabledByDefault = catalogList(true);
        FilterList disabledByDefault = catalogList(false);

        settings.setListEnabled(enabledByDefault, false);
        settings.setListEnabled(disabledByDefault, true);
        AdblockSettings restored = new AdblockSettings(persistence);

        assertFalse(restored.isListEnabled(enabledByDefault));
        assertTrue(restored.isListEnabled(disabledByDefault));
        assertTrue(restored.enabledLists().contains(disabledByDefault));
    }

    @Test
    public void customListsCanBeAddedDisabledAndRemoved() {
        FilterList list = settings.addCustomList(" " + CUSTOM_URL + " ", "");
        assertEquals("lists.example/mine.txt", list.title);
        assertTrue(settings.isListEnabled(list));

        settings.setListEnabled(list, false);
        AdblockSettings restored = new AdblockSettings(persistence);
        FilterList restoredList = restored.customLists().get(0);
        assertEquals(CUSTOM_URL, restoredList.urls.get(0));
        assertFalse(restored.isListEnabled(restoredList));

        restored.removeCustomList(restoredList);
        assertTrue(new AdblockSettings(persistence).customLists().isEmpty());
    }

    @Test
    public void rejectsInvalidAndDuplicateUrls() {
        settings.addCustomList(CUSTOM_URL, "Mine");

        assertUrlError(AdblockSettings.UrlError.DUPLICATE, CUSTOM_URL);
        assertUrlError(AdblockSettings.UrlError.DUPLICATE, catalogList(true).urls.get(0));
        assertUrlError(AdblockSettings.UrlError.INVALID, "http://lists.example/plain.txt");
        assertUrlError(AdblockSettings.UrlError.INVALID, "file:///data/list.txt");
        assertUrlError(AdblockSettings.UrlError.INVALID, "not a url");
    }

    @Test
    public void ignoresRestoredListsWithAnUnsafeId() {
        persistence.lists = "{\"selection\":{},\"custom\":[{\"id\":\"custom-../../x\",\"title\":\"x\",\"url\":\""
                + CUSTOM_URL + "\"}]}";

        assertTrue(new AdblockSettings(persistence).customLists().isEmpty());
    }

    @Test
    public void allowingASiteCoversItsSubdomains() {
        settings.setSiteAllowed("www.example.co.uk", true);

        AdblockSettings restored = new AdblockSettings(persistence);
        assertTrue(restored.isSiteAllowed("news.example.co.uk"));
        assertFalse(restored.isSiteAllowed("other.co.uk"));

        restored.setSiteAllowed("example.co.uk", false);
        assertFalse(restored.isSiteAllowed("www.example.co.uk"));
    }

    private void assertUrlError(AdblockSettings.UrlError error, String url) {
        AdblockSettings.InvalidUrlException exception = assertThrows(
                AdblockSettings.InvalidUrlException.class,
                () -> settings.addCustomList(url, "")
        );
        assertEquals(error, exception.error);
    }

    private static FilterList catalogList(boolean enabledByDefault) {
        for (FilterList list : FilterListCatalog.LISTS) {
            if (list.enabledByDefault == enabledByDefault) return list;
        }
        throw new AssertionError("No such list");
    }

    private static final class FakePersistence implements AdblockSettings.Persistence {
        private boolean enabled = true;
        private String lists = "";
        private String userFilters = "";
        private String allowedSites = "";

        @Override
        public boolean readEnabled() {
            return enabled;
        }

        @Override
        public void writeEnabled(boolean value) {
            enabled = value;
        }

        @Override
        public String readLists() {
            return lists;
        }

        @Override
        public void writeLists(String value) {
            lists = value;
        }

        @Override
        public String readUserFilters() {
            return userFilters;
        }

        @Override
        public void writeUserFilters(String value) {
            userFilters = value;
        }

        @Override
        public String readAllowedSites() {
            return allowedSites;
        }

        @Override
        public void writeAllowedSites(String value) {
            allowedSites = value;
        }
    }
}
