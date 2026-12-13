/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.devFlags;

import java.math.BigDecimal;
import java.util.Locale;

public enum FlagType {
    BOOL, LONG, DOUBLE, STRING;

    // The existing preference file stores every choice as text. Tag new values so that
    // a model named "default" or "42" stays distinct from a reset or an integer override.
    private static final String DOUBLE_PREFIX = "double:";
    private static final String STRING_PREFIX = "string:";

    public String fromInput(String code, String input) {
        if (this == STRING) return STRING_PREFIX + input;
        String number = input.trim();
        if (number.isEmpty()) return FlagState.DEFAULT.toString();
        if (this == DOUBLE) {
            return DOUBLE_PREFIX + checkedDouble(code, number);
        }
        Long.parseLong(number);
        return number;
    }

    static String stringOverride(String stored) {
        return stored.startsWith(STRING_PREFIX) ? stored.substring(STRING_PREFIX.length()) : null;
    }

    static Double doubleOverride(String code, String stored) {
        return stored.startsWith(DOUBLE_PREFIX) ? checkedDouble(code, stored.substring(DOUBLE_PREFIX.length())) : null;
    }

    private static double checkedDouble(String code, String value) {
        double number = Double.parseDouble(value);
        if (!Double.isFinite(number)) throw new NumberFormatException(value);
        // Instagram substitutes its fallback at zero. Positive headroom goes directly to Window.
        if ("109125::1".equals(code) && number != 0 && (number < 1 || number > 10000)) {
            throw new NumberFormatException(value);
        }
        return number;
    }

    public static boolean isExtendedValue(String value) {
        return value.startsWith(DOUBLE_PREFIX) || value.startsWith(STRING_PREFIX);
    }

    public static void validateExtendedValue(String code, String value) {
        doubleOverride(code, value);
    }

    public String inputText(String stored) {
        if (stored == null || FlagState.DEFAULT.toString().equals(stored)) return "";
        if (this == DOUBLE && stored.startsWith(DOUBLE_PREFIX)) {
            // Android's numeric keyboard filters out exponent notation when reopening the dialog.
            return BigDecimal.valueOf(Double.parseDouble(stored.substring(DOUBLE_PREFIX.length())))
                    .stripTrailingZeros().toPlainString();
        }
        if (this == STRING && stored.startsWith(STRING_PREFIX)) return stringOverride(stored);
        return stored;
    }

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
