/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import java.util.ArrayList;
import java.util.List;

/** A filter that runs or, as an exception, stops one of uBlock Origin's scripts on some sites. */
final class ScriptletFilter {
    /** The script's name and then its arguments. Empty in an exception that stops all scripts. */
    final List<String> call;
    final boolean exception;
    /** Whether the filter comes from a list that may use the scripts which can change a page's data. */
    final boolean trusted;

    ScriptletFilter(List<String> call, boolean exception, boolean trusted) {
        this.call = call;
        this.exception = exception;
        this.trusted = trusted;
    }

    /**
     * Splits the text between the parentheses of {@code +js(...)} like uBlock Origin: arguments are
     * separated by commas and may be quoted, and a backslash escapes the character that ends one.
     */
    static List<String> parseCall(String text) {
        List<String> call = new ArrayList<>();
        int position = 0;
        while (position < text.length()) {
            int start = position;
            while (start < text.length() && Character.isWhitespace(text.charAt(start))) start++;
            char quote = start < text.length() ? text.charAt(start) : 0;
            if (quote == '"' || quote == '\'' || quote == '`') {
                int end = indexOfUnescaped(text, quote, start + 1);
                int next = end + 1;
                while (end >= 0 && next < text.length() && Character.isWhitespace(text.charAt(next))) next++;
                if (end >= 0 && (next == text.length() || text.charAt(next) == ',')) {
                    call.add(unescape(text.substring(start + 1, end), quote));
                    position = next + 1;
                    continue;
                }
            }
            int end = indexOfUnescaped(text, ',', start);
            if (end < 0) end = text.length();
            call.add(unescape(text.substring(start, end).trim(), ','));
            position = end + 1;
        }
        return call;
    }

    private static int indexOfUnescaped(String text, char character, int from) {
        for (int index = text.indexOf(character, from); index >= 0; index = text.indexOf(character, index + 1)) {
            if (backslashesBefore(text, index, from) % 2 == 0) return index;
        }
        return -1;
    }

    /** Removes the backslash in front of {@code character}; all others belong to the argument. */
    private static String unescape(String text, char character) {
        if (text.indexOf('\\') < 0) return text;
        StringBuilder unescaped = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == character && backslashesBefore(text, index, 0) % 2 != 0) {
                unescaped.setLength(unescaped.length() - 1);
            }
            unescaped.append(text.charAt(index));
        }
        return unescaped.toString();
    }

    private static int backslashesBefore(String text, int index, int from) {
        int start = index;
        while (start > from && text.charAt(start - 1) == '\\') start--;
        return index - start;
    }
}
