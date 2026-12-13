/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.story;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

public class StorySeenRequestScopeTest {
    private final AtomicLong clock = new AtomicLong();
    private final List<StorySeenKey> completed = new ArrayList<>();
    private final RequestRegistry registry = new RequestRegistry(clock::get, 100, 4, completed::add);
    private final StorySeenKey story = StorySeenKey.from("viewer", "selected");
    private final Object request = new Object();

    @Test
    public void manualPermitIsRequestScoped() {
        assertTrue(registry.register(request, story, null));
        assertFalse(registry.register(new Object(), story, null));
        registry.enter(request);
        assertTrue(registry.isActive());

        Object other = new Object();
        registry.observe(other, Set.of(StorySeenKey.from("viewer", "other")));
        registry.enter(other);
        assertFalse(registry.isActive());
        registry.onStorySeenRequest(true);
        registry.complete(other, response -> true);

        assertTrue(registry.isActive());
        registry.complete(request, response -> true);
        assertFalse(registry.isActive());
        assertFalse(registry.isPending(story));
        assertEquals(List.of(story), completed);
    }

    @Test
    public void failedAndExpiredRequestsDoNotMarkSeen() {
        assertTrue(registry.register(request, story, null));
        registry.enter(request);
        registry.complete(request, response -> false);
        assertTrue(completed.isEmpty());

        Object retry = new Object();
        assertTrue(registry.register(retry, story, null));
        assertTrue(registry.isPending(story));
        clock.addAndGet(101);
        assertFalse(registry.isPending(story));
        registry.enter(retry);
        assertFalse(registry.isActive());
        registry.complete(retry, response -> true);
        assertTrue(completed.isEmpty());
    }
}
