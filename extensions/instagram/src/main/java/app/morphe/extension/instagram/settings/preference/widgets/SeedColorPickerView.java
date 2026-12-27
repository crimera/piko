/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.widgets;

import static app.morphe.extension.instagram.settings.preference.widgets.InstagramPreferenceStyle.dp;
import static app.morphe.extension.instagram.utils.IgStr.str;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import android.widget.SeekBar;

import java.util.function.IntConsumer;

final class SeedColorPickerView extends View {
    private final float[] hsv = new float[3];
    private final float[] saturated = {0, 1, 1};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final IntConsumer onColorChanged;
    final SeekBar hue;
    private final int inset;
    private Shader saturation;
    private Shader brightness;

    SeedColorPickerView(Context context, IntConsumer onColorChanged) {
        super(context);
        this.onColorChanged = onColorChanged;
        inset = dp(context, 10);
        setTag("piko_color_picker");
        setFocusable(true);
        setContentDescription(str("piko_material_you_seed_sv"));
        hue = new SeekBar(context);
        hue.setContentDescription(str("piko_material_you_seed_hue"));
        hue.setMax(360);
        hue.setPadding(inset, 0, inset, 0);
        GradientDrawable rainbow = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED});
        rainbow.setCornerRadius(inset);
        hue.setProgressTintList(null);
        hue.setProgressDrawable(rainbow);
        hue.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    hsv[0] = progress;
                    publish();
                }
            }

            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
    }

    void setColor(int color) {
        float previousHue = hsv[0];
        Color.colorToHSV(color, hsv);
        // Gray has no hue. Keep the selected position, including red at the right edge.
        if (hsv[1] == 0 || (hsv[0] == 0 && previousHue == 360)) hsv[0] = previousHue;
        hue.setProgress(Math.round(hsv[0]));
        invalidate();
    }

    float[] selection() {
        return hsv.clone();
    }

    void restoreSelection(float[] selection) {
        System.arraycopy(selection, 0, hsv, 0, hsv.length);
        hue.setProgress(Math.round(hsv[0]));
        invalidate();
    }

    private void publish() {
        onColorChanged.accept(Color.HSVToColor(hsv));
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        saturation = new LinearGradient(inset, 0, width - inset, 0,
                Color.WHITE, 0x00ffffff, Shader.TileMode.CLAMP);
        brightness = new LinearGradient(0, inset, 0, height - inset,
                Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float right = getWidth() - inset;
        float bottom = getHeight() - inset;
        paint.setStyle(Paint.Style.FILL);
        saturated[0] = hsv[0];
        paint.setColor(Color.HSVToColor(saturated));
        canvas.drawRoundRect(inset, inset, right, bottom, inset, inset, paint);
        paint.setShader(saturation);
        canvas.drawRoundRect(inset, inset, right, bottom, inset, inset, paint);
        paint.setShader(brightness);
        canvas.drawRoundRect(inset, inset, right, bottom, inset, inset, paint);
        paint.setShader(null);
        float x = inset + (right - inset) * hsv[1];
        float y = bottom - (bottom - inset) * hsv[2];
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(inset * .4f);
        paint.setColor(Color.BLACK);
        canvas.drawCircle(x, y, inset * .74f, paint);
        paint.setStrokeWidth(inset * .2f);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(x, y, inset * .74f, paint);
    }

    private static float clamp(float value) {
        return Math.max(0, Math.min(1, value));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) return true;
        if (action == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
        hsv[1] = clamp((event.getX() - inset) / (getWidth() - 2 * inset));
        hsv[2] = 1 - clamp((event.getY() - inset) / (getHeight() - 2 * inset));
        publish();
        if (action == MotionEvent.ACTION_UP) performClick();
        return true;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setStateDescription(str("piko_material_you_seed_levels",
                Math.round(hsv[1] * 100), Math.round(hsv[2] * 100)));
        info.setScrollable(true);
        info.addAction(AccessibilityAction.ACTION_SCROLL_LEFT);
        info.addAction(AccessibilityAction.ACTION_SCROLL_RIGHT);
        info.addAction(AccessibilityAction.ACTION_SCROLL_DOWN);
        info.addAction(AccessibilityAction.ACTION_SCROLL_UP);
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle arguments) {
        if (action == AccessibilityAction.ACTION_SCROLL_LEFT.getId()) adjust(KeyEvent.KEYCODE_DPAD_LEFT);
        else if (action == AccessibilityAction.ACTION_SCROLL_RIGHT.getId()) adjust(KeyEvent.KEYCODE_DPAD_RIGHT);
        else if (action == AccessibilityAction.ACTION_SCROLL_DOWN.getId()) adjust(KeyEvent.KEYCODE_DPAD_DOWN);
        else if (action == AccessibilityAction.ACTION_SCROLL_UP.getId()) adjust(KeyEvent.KEYCODE_DPAD_UP);
        else return super.performAccessibilityAction(action, arguments);
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            return hue.requestFocus(FOCUS_DOWN);
        }
        return adjust(keyCode) || super.onKeyDown(keyCode, event);
    }

    private boolean adjust(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT: hsv[1] = clamp(hsv[1] - .02f); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: hsv[1] = clamp(hsv[1] + .02f); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: hsv[2] = clamp(hsv[2] - .02f); break;
            case KeyEvent.KEYCODE_DPAD_UP: hsv[2] = clamp(hsv[2] + .02f); break;
            default: return false;
        }
        publish();
        return true;
    }
}
