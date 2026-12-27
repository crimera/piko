/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import java.util.List;

/** A filter list the user can turn on: one of uBlock Origin's, or one added by URL. */
final class FilterList {
    final String id;
    final String title;
    final FilterListCatalog.Group group;
    final boolean enabledByDefault;
    /** Mirrors of the same list, in the order they are tried. */
    final List<String> urls;

    FilterList(
            String id,
            String title,
            FilterListCatalog.Group group,
            boolean enabledByDefault,
            List<String> urls
    ) {
        this.id = id;
        this.title = title;
        this.group = group;
        this.enabledByDefault = enabledByDefault;
        this.urls = urls;
    }

    /** uBlock Origin's own lists, the only ones it lets use every scriptlet. */
    boolean isTrusted() {
        return group == FilterListCatalog.Group.DEFAULT;
    }

    boolean isCustom() {
        return group == FilterListCatalog.Group.CUSTOM;
    }
}
