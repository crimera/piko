/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.patches.comment.copyMediaButton;

import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;

@SuppressWarnings("unused")
public final class CopyMediaButton {
    public static final CopyMediaButton A00 = new CopyMediaButton();

    public static int getLabelResourceId() {
        return ResourceUtils.getIdentifier(ResourceType.STRING, "piko_copy_media");
    }
}
