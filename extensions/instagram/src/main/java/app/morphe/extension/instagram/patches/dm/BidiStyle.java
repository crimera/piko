/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.dm;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.text.style.MetricAffectingSpan;
import android.text.style.ReplacementSpan;
import android.view.View;

import app.morphe.extension.shared.Utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class BidiStyle {
    private static final int RTL = 2;
    private static final int CONTENT = 3;
    // Internal marker, normalized to Compose Content before intrinsic measurement.
    private static final int CONTENT_WITH_MENTIONS = 6;
    private static final String HANDLE = "@[A-Za-z0-9_](?:[A-Za-z0-9_.]*[A-Za-z0-9_])?";
    private static final Pattern LEADING_MENTIONS = Pattern.compile(
            "(?:[\\p{Cf}\\p{Zs}\\t]*" + HANDLE + "[\\p{Cf}]*[\\p{Zs}\\t,،:;؛.!?؟]+)+");
    private static final Pattern ACCOUNT_NAME = Pattern.compile("(?<![\\p{L}\\p{N}_.@])" + HANDLE);
    private static final Pattern LEADING_LATIN_WORD = Pattern.compile("[\\p{Zs}\\t]*[A-Za-z][A-Za-z0-9_-]*[\\p{Zs}\\t]+");

    private BidiStyle() {}

    public static Object comment(CharSequence text, Object style) {
        Context context = Utils.getContext();
        if (context == null) return style;
        int side = context.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? 2 : 1;
        return withContentDirection(style, side, ACCOUNT_NAME.matcher(text).find() ? CONTENT_WITH_MENTIONS : CONTENT);
    }

    public static Object composer(Object style, Object state) {
        return withContentDirection(style, 0, messageDirection(draftText(state)), true);
    }

    public static int messageDirection(CharSequence text) {
        if (text == null) return CONTENT;
        Matcher word = LEADING_LATIN_WORD.matcher(text);
        if (!word.lookingAt()) return CONTENT;
        int body = word.end();
        if (!TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(text, body, text.length() - body)) return CONTENT;

        // A single Latin name can open an RTL sentence. Require two RTL words
        // and keep first-strong for multiple paragraphs so each can resolve independently.
        int rtlWords = 0;
        boolean inRtlWord = false;
        for (int offset = body; offset < text.length();) {
            int codePoint = Character.codePointAt(text, offset);
            byte direction = Character.getDirectionality(codePoint);
            if (direction == Character.DIRECTIONALITY_PARAGRAPH_SEPARATOR) return CONTENT;
            boolean rtl = direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT
                    || direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC;
            if (rtl && !inRtlWord) rtlWords++;
            if (direction != Character.DIRECTIONALITY_NONSPACING_MARK) inRtlWord = rtl;
            offset += Character.charCount(codePoint);
        }
        return rtlWords >= 2 ? RTL : CONTENT;
    }

    public static int layoutDirection(int direction) {
        return direction == CONTENT_WITH_MENTIONS ? CONTENT : direction;
    }

    public static CharSequence layoutMentions(Object style, CharSequence text) {
        return textDirection(style) == CONTENT_WITH_MENTIONS ? isolateMentions(text) : text;
    }

    private static CharSequence isolateMentions(CharSequence text) {
        // Builders are updated in place because their callers can keep a reference to them.
        Spannable layoutText = text instanceof SpannableStringBuilder ? (Spannable) text : null;
        Matcher prefix = LEADING_MENTIONS.matcher(text);
        Matcher mentions = ACCOUNT_NAME.matcher(text);
        for (int start = 0; start < text.length();) {
            int end = start;
            while (end < text.length() &&
                    Character.getDirectionality(text.charAt(end)) != Character.DIRECTIONALITY_PARAGRAPH_SEPARATOR) {
                end++;
            }
            prefix.region(start, end);
            int bodyStart = prefix.lookingAt() ? prefix.end() : start;
            // An opening isolate would hide the paragraph's text from the first-strong check.
            while (bodyStart < end && Character.getType(text.charAt(bodyStart)) == Character.FORMAT) bodyStart++;
            if (TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(text, bodyStart, end - bodyStart)) {
                mentions.region(start, end);
                while (mentions.find()) {
                    if (layoutText == null) layoutText = new SpannableString(text);
                    if (layoutText.getSpans(mentions.start(), mentions.end(), ReplacementSpan.class).length == 0) {
                        // Android sees each mention as a neutral object for paragraph direction.
                        // The span draws the original characters as a single LTR run.
                        layoutText.setSpan(new MentionSpan(), mentions.start(), mentions.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
            }
            start = end + 1;
        }
        return layoutText == null ? text : layoutText;
    }

    private static final class MentionSpan extends ReplacementSpan {
        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt metrics) {
            return (int) Math.ceil(paint.measureText(text, start, end));
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top,
                         int baseline, int bottom, Paint paint) {
            TextPaint drawPaint = new TextPaint(paint);
            if (text instanceof Spanned) {
                Spanned spanned = (Spanned) text;
                // TextLine supplies metric styling to ReplacementSpan but skips draw-only spans.
                for (CharacterStyle style : spanned.getSpans(start, end, CharacterStyle.class)) {
                    if (!(style instanceof MetricAffectingSpan)
                            && spanned.getSpanStart(style) <= start && spanned.getSpanEnd(style) >= end) {
                        style.updateDrawState(drawPaint);
                    }
                }
            }
            canvas.drawTextRun(text, start, end, start, end, x, baseline + drawPaint.baselineShift, false, drawPaint);
        }
    }

    /**
     * @param style      Style passed by the message row, or null when the renderer would use its default.
     * @param localStyle The renderer's default style.
     */
    public static Object message(Object style, Object localStyle, CharSequence text) {
        int direction = messageDirection(text);
        if (direction == CONTENT && text != null && ACCOUNT_NAME.matcher(text).find()) {
            direction = CONTENT_WITH_MENTIONS;
        }
        // Quoted messages share this renderer and can inherit a fixed direction.
        return withContentDirection(style == null ? localStyle : style, 0, direction, true);
    }

    /** Comments drawn by Litho resolve their direction from the first strong character of this text. */
    public static Object commentText(Object text) {
        return text instanceof CharSequence ? isolateMentions((CharSequence) text) : text;
    }

    private static Object withContentDirection(Object style, int defaultAlignment, int direction) {
        return withContentDirection(style, defaultAlignment, direction, false);
    }

    private static Object withContentDirection(Object style, int defaultAlignment, int direction,
                                               boolean replaceFixedDirection) {
        if (style == null) return null;
        int originalDirection = textDirection(style);
        if (originalDirection != 0 && (!replaceFixedDirection || originalDirection > 2)) return style;
        int alignment = textAlignment(style);
        return copyStyle(style, alignment == 0 ? defaultAlignment : alignment, direction);
    }

    // The patch replaces the methods below with direct access to Instagram's text style and message box.

    static int textAlignment(Object style) {
        return 0;
    }

    static int textDirection(Object style) {
        return 0;
    }

    static Object copyStyle(Object style, int alignment, int direction) {
        return style;
    }

    static CharSequence draftText(Object state) {
        return null;
    }
}
