/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.dm;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import app.morphe.extension.shared.MarkChatAsReadScope;

public class PendingReadReceiptsTest {
    @Test
    public void onlyTakesLatestReceiptOnce() {
        PendingReadReceipts pending = new PendingReadReceipts();
        Object session = new Object();
        MarkChatAsReadScope.Operation latest = () -> {};
        pending.remember(session, "thread", () -> {});
        pending.remember(session, "thread", latest);

        assertNull(pending.take(new Object(), "thread"));
        assertNull(pending.take(session, "other"));
        assertSame(latest, pending.take(session, "thread"));
        assertNull(pending.take(session, "thread"));
    }
}
