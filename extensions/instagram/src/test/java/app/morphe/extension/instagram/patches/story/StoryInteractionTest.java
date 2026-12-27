/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.story;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.concurrent.atomic.AtomicLong;

import org.junit.Test;

import app.morphe.extension.instagram.patches.story.StorySeenButton.CapturedStory;

public class StoryInteractionTest {
    private enum Source { USER_REEL, PRIVATE_STORY_REEL, HIGHLIGHT }

    private final Object session = new Object();
    private final AtomicLong clock = new AtomicLong();
    private final PendingStoryInteractions pending = new PendingStoryInteractions(clock::get);
    private final StorySeenKey first = StorySeenKey.from("viewer", "1_42");
    private final StorySeenKey second = StorySeenKey.from("viewer", "2_42");
    private final CapturedStory a = new CapturedStory(session, new Object(), new Object(), Source.USER_REEL);
    private final CapturedStory b = new CapturedStory(session, new Object(), a.reel, Source.PRIVATE_STORY_REEL);

    @Test
    public void outOfOrderSuccessUsesTheOriginalSlideOnce() {
        Object like = new Object();
        pending.capture(first, a);
        pending.start(session, first, "send-id");
        pending.capture(second, b);
        pending.start(session, second, like);
        pending.capture(first, a);

        assertNull(pending.take(session, new Object()));
        assertNull(pending.take(session, "ordinary-dm"));
        assertSame(b, pending.take(session, like).story);
        assertSame(a, pending.take(session, new String("send-id")).story);
        assertNull(pending.take(session, like));
        assertNull(pending.take(session, "send-id"));
    }

    @Test
    public void requiresExactSlideAndSessionBeforeDispatchAndOnSuccess() {
        Object other = new Object();
        pending.capture(first, a);
        pending.start(session, second, "missing");
        pending.start(other, first, "other");
        pending.start(session, first, "sent");
        assertNull(pending.take(session, "missing"));
        assertNull(pending.take(other, "other"));
        assertNull(pending.take(other, "sent"));
        pending.capture(StorySeenKey.from("other", "1_42"),
                new CapturedStory(other, a.item, a.reel, a.source));
        assertNull(pending.take(session, "sent"));
    }

    @Test
    public void switchingAccountsDropsSendsEvenAfterTheHeaderExpired() {
        pending.capture(first, a);
        clock.incrementAndGet();
        pending.start(session, first, "late-send");
        clock.set(PendingStoryInteractions.TTL_MILLIS);
        pending.capture(StorySeenKey.from("other", "1_42"),
                new CapturedStory(new Object(), a.item, a.reel, a.source));
        assertNull(pending.take(session, "late-send"));
    }

    @Test
    public void unsupportedRebindCannotReuseAnEarlierRegularStory() {
        pending.capture(first, a);
        pending.capture(first, new CapturedStory(session, a.item, a.reel, Source.HIGHLIGHT));
        pending.start(session, first, "highlight");
        assertNull(pending.take(session, "highlight"));
    }

    @Test
    public void disabledExpiredAndCancelledSendsCannotRevealAView() {
        pending.capture(first, a);
        pending.start(session, first, "disabled");
        pending.clear();
        assertNull(pending.take(session, "disabled"));
        pending.capture(first, a);
        pending.start(session, first, "cancelled");
        pending.take(session, "cancelled");
        assertNull(pending.take(session, "cancelled"));
        pending.start(session, first, "expired");
        clock.addAndGet(PendingStoryInteractions.TTL_MILLIS + 1);
        assertNull(pending.take(session, "expired"));
        pending.start(session, first, "old-capture");
        assertNull(pending.take(session, "old-capture"));
    }
}
