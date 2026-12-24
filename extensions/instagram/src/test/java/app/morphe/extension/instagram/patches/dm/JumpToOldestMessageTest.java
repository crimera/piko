/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.dm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowChoreographer;

import java.time.Duration;

import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE, shadows = {
        JumpToOldestMessageTest.ChatResources.class, JumpToOldestMessageTest.ChatBridge.class
})
public class JumpToOldestMessageTest {
    private static final int MESSAGES = 0x7f010001;
    private static final int COMPOSE_HOST = 0x7f010002;
    private static final int ROW_LOOKUP = 0x7f010003;

    @Implements(value = ResourceUtils.class, isInAndroidSdk = false)
    public static class ChatResources {
        @Implementation
        protected static int getIdentifier(ResourceType type, String name) {
            return switch (name) {
                case "message_list" -> MESSAGES;
                case "direct_thread_lazy_column_host" -> COMPOSE_HOST;
                case "direct_thread_row_anchor_lookup" -> ROW_LOOKUP;
                default -> 0;
            };
        }
    }

    @Implements(value = JumpToOldestMessage.class, isInAndroidSdk = false)
    public static class ChatBridge {
        @Implementation
        protected static boolean historyComplete(Object thread) {
            return ((JumpToOldestMessageTest) thread).complete;
        }

        @Implementation
        protected static float scrollCompose(Object lookup, float distance) {
            View rows = (View) lookup;
            if (!rows.isEnabled()) return Float.NaN;
            int consumed = Math.min(rows.getScrollY(), (int) distance);
            rows.scrollBy(0, -consumed);
            return consumed;
        }
    }

    private FrameLayout chat;
    private View messages;
    private View arrow;
    private CharSequence label;
    private boolean complete;

    @Before
    public void openChat() {
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        Utils.setContext(RuntimeEnvironment.getApplication());
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        chat = new FrameLayout(activity);
        activity.setContentView(chat);
        messages = new View(activity) {
            @Override
            public boolean canScrollVertically(int direction) {
                return direction < 0 && getScrollY() > 0;
            }

            @Override
            public void scrollBy(int x, int y) {
                scrollTo(0, Math.max(0, getScrollY() + y));
            }
        };
        messages.setId(MESSAGES);
        chat.addView(messages);
        FrameLayout header = new FrameLayout(activity);
        chat.addView(header);
        JumpToOldestMessage.addButton(header, chat, this);
        arrow = header.getChildAt(0);
        label = arrow.getContentDescription();
        advance(50);
        assertTrue(messages.getHeight() > 0);
    }

    @After
    public void closeChat() {
        if (chat != null) chat.removeAllViews();
    }

    private void advance(long millis) {
        // A paused Choreographer delivers only one frame per clock update.
        long frameMillis = ShadowChoreographer.getFrameDelay().toMillis();
        while (millis > 0) {
            long step = Math.min(millis, frameMillis);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(step));
            millis -= step;
        }
    }

    @Test
    public void keepsScrollingWhenTheLastPageIsDrawnAfterTheLoaderFinishes() {
        assertTrue(arrow.performClick());
        advance(500);
        complete = true;
        messages.getViewTreeObserver().dispatchOnPreDraw();
        advance(300);
        assertNotEquals(label, arrow.getContentDescription());
        messages.scrollTo(0, messages.getHeight());
        assertTrue(messages.canScrollVertically(-1));

        advance(1500);
        assertEquals(0, messages.getScrollY());
        assertEquals(label, arrow.getContentDescription());
    }

    private View showComposeChat() {
        messages.setVisibility(View.GONE);
        View host = new View(chat.getContext());
        host.setId(COMPOSE_HOST);
        host.setTag(ROW_LOOKUP, host);
        chat.addView(host);
        advance(50);
        assertTrue(host.getHeight() > 0);
        return host;
    }

    private void assertSmoothScrollAndCancel(View list) {
        int height = list.getHeight();
        list.scrollTo(0, 2 * height);

        arrow.performClick();
        advance(48);
        int first = list.getScrollY();
        advance(32);
        int second = list.getScrollY();
        arrow.performClick();
        advance(500);

        assertTrue("Position at 48 ms: " + first, first > height && first < 2 * height);
        assertTrue("Position at 80 ms: " + second, second > height && second < first);
        assertEquals(second, list.getScrollY());
        assertEquals(label, arrow.getContentDescription());
    }

    @Test
    public void movesInFrameSizedStepsOnTheLegacyList() {
        assertSmoothScrollAndCancel(messages);
    }

    @Test
    public void movesInFrameSizedStepsOnTheVisibleComposeChat() {
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(8));
        assertSmoothScrollAndCancel(showComposeChat());
    }

    @Test
    public void waitsForComposeRowsAndStopsAtTheOldestMessage() {
        View host = showComposeChat();
        host.setEnabled(false);
        complete = true;
        arrow.performClick();
        advance(1000);
        assertNotEquals(label, arrow.getContentDescription());

        host.scrollTo(0, host.getHeight());
        host.setEnabled(true);
        advance(1500);
        assertEquals(0, host.getScrollY());
        assertEquals(label, arrow.getContentDescription());
    }

    @Test
    public void releasesControlsIfTheChatIsClosedWhileWaiting() {
        arrow.performClick();
        assertNotEquals(label, arrow.getContentDescription());
        chat.removeView(messages);
        assertEquals(label, arrow.getContentDescription());
    }
}
