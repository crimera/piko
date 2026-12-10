package app.morphe.extension.instagram.patches.dm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class SavedMessagesHookOverlayTest {

    static class BaseViewHolder {
        View itemView;
    }

    static class LegacyRowHolder extends BaseViewHolder {
        View optionalStubZero = null;
        View optionalStubOne = null;
    }

    static class FakeMessageIdentifier {
        final String id;

        FakeMessageIdentifier(String id) {
            this.id = id;
        }
    }

    static class BulkSelectModel {
        int visibility;
        long timestampMs;
        boolean checked;
        FakeMessageIdentifier msgId;
    }

    static class NestedWrapperIdentifier {
        FakeMessageIdentifier identifier;
    }

    static class FakeRowUiModel {
        NestedWrapperIdentifier mediaContent;
        BulkSelectModel bulkSelector;
    }

    @Test
    public void extractHolderViewSkipsNullableChildFieldsAndPrefersSuperclassRootGroup() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout root = new FrameLayout(context);
        LegacyRowHolder holder = new LegacyRowHolder();
        holder.itemView = root;
        holder.optionalStubZero = null;
        holder.optionalStubOne = new View(context);

        assertSame(root, SavedMessagesHook.extractHolderView(holder));
    }

    @Test
    public void findDeletedIdMatchesTwoHopsDeep() {
        String id = "33146525296129119908080312161140736";
        SavedMessagesHook.markDeletedChatIds(id, null);

        FakeRowUiModel uiModel = new FakeRowUiModel();
        uiModel.mediaContent = new NestedWrapperIdentifier();
        uiModel.mediaContent.identifier = new FakeMessageIdentifier(id);

        assertEquals(id, SavedMessagesHook.findDeletedIdInModels(null, uiModel, null));
    }

    @Test
    public void syncComposeBulkSelectPaddingAppliesAndClearsWithSelectorVisibility() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout composeView = new FrameLayout(context);
        composeView.setPaddingRelative(4, 2, 6, 3);

        FakeRowUiModel visibleModel = new FakeRowUiModel();
        visibleModel.bulkSelector = new BulkSelectModel();
        visibleModel.bulkSelector.visibility = View.VISIBLE;
        visibleModel.bulkSelector.timestampMs = 1700000000000L;
        visibleModel.bulkSelector.checked = false;
        visibleModel.bulkSelector.msgId = new FakeMessageIdentifier("id-1");

        assertTrue(SavedMessagesHook.isBulkSelectVisible(visibleModel, null));
        SavedMessagesHook.syncComposeBulkSelectPadding(composeView, visibleModel, null);

        int expectedExtra = Math.round(18f * context.getResources().getDisplayMetrics().density);
        assertEquals(4 + expectedExtra, composeView.getPaddingStart());
        assertEquals(2, composeView.getPaddingTop());
        assertEquals(6, composeView.getPaddingEnd());
        assertEquals(3, composeView.getPaddingBottom());

        visibleModel.bulkSelector.visibility = View.GONE;
        assertFalse(SavedMessagesHook.isBulkSelectVisible(visibleModel, null));
        SavedMessagesHook.syncComposeBulkSelectPadding(composeView, visibleModel, null);
        assertEquals(4, composeView.getPaddingStart());
    }
}
