/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Resolves the {@code !#if} and {@code !#include} directives of a downloaded list, so that the
 * stored copy holds plain filters only.
 */
final class FilterListPreprocessor {
    interface Fetcher {
        String fetch(String url) throws IOException;
    }

    private static final int MAX_INCLUDE_DEPTH = 3;

    private final Fetcher fetcher;

    FilterListPreprocessor(Fetcher fetcher) {
        this.fetcher = fetcher;
    }

    String process(String url, String text) throws IOException {
        StringBuilder output = new StringBuilder(text.length());
        append(url, text, 0, output);
        return output.toString();
    }

    private void append(String url, String text, int depth, StringBuilder output) throws IOException {
        // One entry per open "!#if": whether its current branch is kept.
        Deque<Boolean> branches = new ArrayDeque<>();
        for (String rawLine : text.split("\n")) {
            String line = rawLine.trim();
            if (line.startsWith("!#if ")) {
                branches.push(evaluate(line.substring(5)));
            } else if (line.equals("!#else")) {
                if (!branches.isEmpty()) branches.push(!branches.pop());
            } else if (line.equals("!#endif")) {
                if (!branches.isEmpty()) branches.pop();
            } else if (!branches.contains(false)) {
                if (line.startsWith("!#include ")) {
                    String included = depth < MAX_INCLUDE_DEPTH ? resolveInclude(url, line.substring(10).trim()) : null;
                    if (included != null) append(included, fetcher.fetch(included), depth + 1, output);
                } else if (!line.isEmpty() && line.charAt(0) != '!') {
                    output.append(line).append('\n');
                }
            }
        }
    }

    /** Like uBlock Origin, only files next to or below the including list can be included. */
    static String resolveInclude(String listUrl, String path) {
        if (path.isEmpty() || path.startsWith("/") || path.contains("..") || path.contains(":")) return null;
        try {
            return URI.create(listUrl).resolve(path).toString();
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /** Evaluates a condition for a Chromium-based mobile blocker without HTML filtering. */
    static boolean evaluate(String expression) {
        return new Condition(expression.replace(" ", "").replace("\t", "")).parseOr();
    }

    private static final class Condition {
        private final String source;
        private int position;

        Condition(String source) {
            this.source = source;
        }

        boolean parseOr() {
            boolean result = parseAnd();
            while (accept("||")) result |= parseAnd();
            return result;
        }

        private boolean parseAnd() {
            boolean result = parseTerm();
            while (accept("&&")) result &= parseTerm();
            return result;
        }

        private boolean parseTerm() {
            if (accept("!")) return !parseTerm();
            if (accept("(")) {
                boolean result = parseOr();
                accept(")");
                return result;
            }
            int start = position;
            while (position < source.length()
                    && (Character.isLetterOrDigit(source.charAt(position)) || source.charAt(position) == '_')) {
                position++;
            }
            return switch (source.substring(start, position)) {
                case "true", "env_chromium", "env_mobile", "ext_ublock", "cap_user_stylesheet" -> true;
                default -> false;
            };
        }

        private boolean accept(String token) {
            if (!source.startsWith(token, position)) return false;
            position += token.length();
            return true;
        }
    }
}
