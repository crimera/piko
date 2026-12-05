/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.navigation;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.ResourceUtils.ResourceType;

@SuppressWarnings("unused")
public final class LiquidGlassDock {
    private static final String GRADIENT_VIEW_ID_NAME = "floating_tab_bar_nav_bar_gradient";
    private static final String SHADOW_VIEW_ID_NAME = "tab_bar_shadow";
    private static final String TAB_BAR_ID_NAME = "tab_bar";

    private static final WeakHashMap<View, DockController> CONTROLLERS = new WeakHashMap<>();
    private static int cachedGradientId = -1;
    private static int cachedShadowId = -1;
    private static int cachedTabBarId = -1;

    /**
     * Ported from NexText's PitchBlackChrome.kt (`LIQUID_GLASS_REFRACTION_AGSL`).
     */
    static final String LIQUID_GLASS_REFRACTION_AGSL = ""
            + "uniform shader contents;\n"
            + "uniform float2 uSize;\n"
            + "uniform float uRadius;\n"
            + "uniform float4 uAccent;\n"
            + "uniform float uExpand;\n"
            + "uniform float uFrost;\n"
            + "uniform float uRim;\n"
            + "uniform float uFlat;\n"
            + "uniform float4 uInk;\n"
            + "\n"
            + "float sdRoundedBox(float2 p, float2 b, float r) {\n"
            + "    float2 q = abs(p) - b + float2(r);\n"
            + "    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;\n"
            + "}\n"
            + "\n"
            + "half4 main(float2 fragCoord) {\n"
            + "    float2 halfSize = uSize * 0.5;\n"
            + "    float2 p = fragCoord - halfSize;\n"
            + "    float r = min(uRadius, min(halfSize.x, halfSize.y));\n"
            + "    float d = sdRoundedBox(p, halfSize, r);\n"
            + "    if (d > 0.0) {\n"
            + "        return half4(0.0);\n"
            + "    }\n"
            + "    float2 eps = float2(1.5, 0.0);\n"
            + "    float2 grad = float2(\n"
            + "        sdRoundedBox(p + eps.xy, halfSize, r) - sdRoundedBox(p - eps.xy, halfSize, r),\n"
            + "        sdRoundedBox(p + eps.yx, halfSize, r) - sdRoundedBox(p - eps.yx, halfSize, r)\n"
            + "    );\n"
            + "    float gradLen = length(grad);\n"
            + "    float2 n = gradLen > 1e-4 ? (grad / gradLen) : float2(0.0, -1.0);\n"
            + "    float distIn = -d;\n"
            + "    float frost = clamp(uFrost, 0.0, 1.0);\n"
            + "    float expandP = clamp(uExpand, 0.0, 1.0);\n"
            + "    float flatness = clamp(uFlat, 0.0, 1.0);\n"
            + "    float thickness = mix(28.0 + 8.0 * expandP, 22.0 + 8.0 * expandP, flatness);\n"
            + "    float edgeRatio = clamp(distIn / thickness, 0.0, 1.0);\n"
            + "    float bendFactor = pow(1.0 - edgeRatio, 2.2);\n"
            + "    float bendAmount = bendFactor * mix(26.0 + 20.0 * expandP, 20.0 + 16.0 * expandP, flatness);\n"
            + "    float2 lo = float2(1.0);\n"
            + "    float2 hi = max(uSize - float2(1.0), lo);\n"
            + "    float2 refractCoord = clamp(fragCoord - n * bendAmount, lo, hi);\n"
            + "    half4 cBase = (\n"
            + "        contents.eval(refractCoord) +\n"
            + "        contents.eval(clamp(refractCoord + float2(0.85, 0.85), lo, hi)) +\n"
            + "        contents.eval(clamp(refractCoord + float2(-0.85, 0.85), lo, hi)) +\n"
            + "        contents.eval(clamp(refractCoord + float2(0.0, -1.0), lo, hi))\n"
            + "    ) * 0.25;\n"
            + "    half4 acc = cBase;\n"
            + "    float taps = 1.0;\n"
            + "    if (frost > 0.02) {\n"
            + "        float radius = 1.5 + 10.0 * frost;\n"
            + "        for (int i = 0; i < 12; i++) {\n"
            + "            float fi = float(i);\n"
            + "            float ang = fi * 2.39996323;\n"
            + "            float rr = radius * sqrt((fi + 0.5) / 12.0);\n"
            + "            float2 off = float2(cos(ang), sin(ang)) * rr;\n"
            + "            acc += contents.eval(clamp(refractCoord + off, lo, hi));\n"
            + "            taps += 1.0;\n"
            + "        }\n"
            + "    }\n"
            + "    float3 rgb = (acc / taps).rgb;\n"
            + "    float rimBlur = 2.0 * (1.0 - edgeRatio) * (1.0 - 0.5 * frost);\n"
            + "    if (rimBlur > 0.35) {\n"
            + "        half4 c1 = contents.eval(clamp(refractCoord + float2(rimBlur, 0.0), lo, hi));\n"
            + "        half4 c2 = contents.eval(clamp(refractCoord - float2(rimBlur, 0.0), lo, hi));\n"
            + "        half4 c3 = contents.eval(clamp(refractCoord + float2(0.0, rimBlur), lo, hi));\n"
            + "        half4 c4 = contents.eval(clamp(refractCoord - float2(0.0, rimBlur), lo, hi));\n"
            + "        rgb = mix(rgb, (rgb + c1.rgb + c2.rgb + c3.rgb + c4.rgb) * 0.2, 0.55);\n"
            + "    }\n"
            + "    float luma = dot(rgb, float3(0.299, 0.587, 0.114));\n"
            + "    rgb = mix(float3(luma), rgb, mix(1.15, 1.08, flatness));\n"
            + "    float film = 0.36 * frost * (1.0 - 0.75 * flatness);\n"
            + "    rgb = mix(rgb, mix(rgb, float3(1.0), 0.45) + float3(0.02), film);\n"
            + "    rgb = mix(rgb, float3(1.0), 0.03 * flatness);\n"
            + "    float bodyShade = smoothstep(-0.1, 1.0, p.y / max(halfSize.y, 1.0)) * 0.10 * (1.0 - 0.5 * flatness);\n"
            + "    rgb *= (1.0 - bodyShade);\n"
            + "    float rimMult = uRim * (2.22 + 0.60 * expandP);\n"
            + "    float outerHairline = smoothstep(2.6, 0.0, distIn);\n"
            + "    float groove = smoothstep(1.5, 4.0, distIn) * (1.0 - smoothstep(4.0, 7.5, distIn));\n"
            + "    rgb *= (1.0 - 0.50 * groove * clamp(rimMult, 0.0, 1.3));\n"
            + "    float innerBevelBand = smoothstep(3.5, 8.5, distIn) * (1.0 - smoothstep(8.5, 20.0, distIn));\n"
            + "    float topLeftLight = clamp(dot(-n, normalize(float2(0.35, 0.94))), 0.0, 1.0);\n"
            + "    float bottomLight = clamp(n.y, 0.0, 1.0);\n"
            + "    float dirLight = pow(topLeftLight, 1.3) * 0.95 + pow(bottomLight, 1.6) * 0.55;\n"
            + "    float fresnelGlow = pow(1.0 - edgeRatio, 2.8) * (0.32 + 0.30 * expandP);\n"
            + "    float hairline = outerHairline * (0.45 + 0.35 * expandP + 0.25 * dirLight);\n"
            + "    float bead = innerBevelBand * dirLight * (0.28 + 0.62 * expandP) + fresnelGlow * 0.22;\n"
            + "    float spec = (hairline + bead) * rimMult;\n"
            + "    rgb += uInk.rgb * spec;\n"
            + "    return half4(clamp(rgb, 0.0, 1.0), 1.0);\n"
            + "}\n";

    public enum GlassStyle {
        CLEAR("clear", 0.18f, 0.42f, 0.14f),
        FROSTED("frosted", 0.50f, 0.45f, 0.22f),
        SMOKED("smoked", 0.72f, 0.48f, 0.36f);

        final String key;
        final float frost;
        final float rim;
        final float bodyTintAlpha;

        GlassStyle(String key, float frost, float rim, float bodyTintAlpha) {
            this.key = key;
            this.frost = frost;
            this.rim = rim;
            this.bodyTintAlpha = bodyTintAlpha;
        }
    }

    private LiquidGlassDock() {
    }

    public static void onFloatingTabBarStyled(@Nullable View tabBar) {
        onFloatingTabBarStyled(tabBar != null ? unwrapActivity(tabBar.getContext()) : null, tabBar);
    }

    public static void onFloatingTabBarStyled(@Nullable Activity activity, @Nullable View tabBar) {
        if (tabBar == null || !Pref.liquidGlassDock()) return;
        if (activity == null) {
            activity = unwrapActivity(tabBar.getContext());
        }
        try {
            Rect insets = extractInsets(tabBar.getBackground());
            DockController controller = getOrCreateController(tabBar);
            controller.attach(activity, tabBar);
            controller.setStyle(resolveStyle(Pref.liquidGlassDockStyle()));
            InsetDrawable wrapped = new InsetDrawable(
                    controller.drawable,
                    insets.left,
                    insets.top,
                    insets.right,
                    insets.bottom
            );
            tabBar.setBackground(wrapped);
            tabBar.setElevation(0f);
            stripExistingTabItemPills(tabBar, controller);
        } catch (Throwable t) {
            Logger.printException(() -> "LiquidGlassDock: onFloatingTabBarStyled failed", t);
        }
    }

    public static boolean shouldSuppressFloatingGradient() {
        return Pref.liquidGlassDock();
    }

    @Nullable
    private static Activity unwrapActivity(@Nullable Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    public static boolean onTabBarColorUpdated(@Nullable View view, int color) {
        if (view == null || !Pref.liquidGlassDock()) return false;
        try {
            if (!isLiquidGlassBackground(view)) return false;
            DockController controller = CONTROLLERS.get(view);
            if (controller != null) {
                controller.setBarColor(color);
            }
            return true;
        } catch (Throwable t) {
            Logger.printException(() -> "LiquidGlassDock: onTabBarColorUpdated failed", t);
            return false;
        }
    }

    public static void onFloatingGradientUpdated(@Nullable Activity activity, @Nullable View tabBar) {
        if (tabBar == null || !Pref.liquidGlassDock()) return;
        try {
            ViewParent parent = tabBar.getParent();
            if (!(parent instanceof ViewGroup)) return;
            ViewGroup parentGroup = (ViewGroup) parent;
            int gradientId = resolveGradientId();
            if (gradientId != 0) {
                View gradientView = parentGroup.findViewById(gradientId);
                if (gradientView != null && gradientView.getVisibility() != View.GONE) {
                    gradientView.setVisibility(View.GONE);
                }
            }
        } catch (Throwable t) {
            Logger.printException(() -> "LiquidGlassDock: onFloatingGradientUpdated failed", t);
        }
    }

    @Nullable
    public static Drawable filterTabItemBackground(@Nullable View tabItemView, @Nullable Drawable original) {
        if (tabItemView == null || !Pref.liquidGlassDock()) return original;
        try {
            ViewParent parent = tabItemView.getParent();
            if (parent instanceof View) {
                View parentView = (View) parent;
                DockController controller = CONTROLLERS.get(parentView);
                if (controller != null) {
                    controller.onSelectionPulse();
                    return null;
                }
                int tabBarId = resolveTabBarId();
                if (tabBarId != 0 && parentView.getId() == tabBarId && isFloatingStyleTagged(parentView)) {
                    return null;
                }
            }
        } catch (Throwable t) {
            Logger.printException(() -> "LiquidGlassDock: filterTabItemBackground failed", t);
        }
        return original;
    }

    static GlassStyle resolveStyle(@Nullable String key) {
        if (key != null) {
            for (GlassStyle style : GlassStyle.values()) {
                if (style.key.equalsIgnoreCase(key.trim())) {
                    return style;
                }
            }
        }
        return GlassStyle.FROSTED;
    }

    static float computeRelativeLuminance(int color) {
        float r = Color.red(color) / 255f;
        float g = Color.green(color) / 255f;
        float b = Color.blue(color) / 255f;
        return 0.299f * r + 0.587f * g + 0.114f * b;
    }

    static boolean isDarkColor(int color) {
        return computeRelativeLuminance(color) < 0.45f;
    }

    static float[] computeJellyDeltas(float animatedIndex, float targetIndex, float velocity) {
        float speed = Math.abs(velocity);
        boolean approaching = (targetIndex - animatedIndex) * velocity > 0f;
        float jelly = clamp(speed / 7.5f, 0f, 1f);
        float widthDelta = approaching ? jelly * 0.19f : -jelly * 0.13f;
        float heightDelta = approaching ? -jelly * 0.10f : jelly * 0.11f;
        return new float[]{widthDelta, heightDelta};
    }

    static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static boolean isFloatingStyleTagged(View tabBar) {
        // If background is already wrapped in InsetDrawable, floating capsule is active.
        return tabBar.getBackground() instanceof InsetDrawable;
    }

    private static boolean isLiquidGlassBackground(View view) {
        Drawable bg = view.getBackground();
        if (bg instanceof LiquidGlassCapsuleDrawable) return true;
        if (bg instanceof InsetDrawable) {
            return ((InsetDrawable) bg).getDrawable() instanceof LiquidGlassCapsuleDrawable;
        }
        return false;
    }

    private static Rect extractInsets(@Nullable Drawable background) {
        Rect out = new Rect();
        if (background instanceof InsetDrawable) {
            background.getPadding(out);
        }
        return out;
    }

    private static void stripExistingTabItemPills(View tabBar, DockController controller) {
        if (!(tabBar instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) tabBar;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child != null) {
                Drawable bg = child.getBackground();
                if (bg instanceof StateListDrawable || bg instanceof LayerDrawable) {
                    child.setBackground(null);
                }
            }
        }
        controller.syncSelectionImmediate(group);
    }

    private static DockController getOrCreateController(View tabBar) {
        DockController existing = CONTROLLERS.get(tabBar);
        if (existing != null) return existing;
        DockController created = new DockController(tabBar.getContext());
        CONTROLLERS.put(tabBar, created);
        return created;
    }

    private static int resolveGradientId() {
        if (cachedGradientId == -1) {
            cachedGradientId = ResourceUtils.getIdentifier(ResourceType.ID, GRADIENT_VIEW_ID_NAME);
        }
        return cachedGradientId;
    }

    private static int resolveShadowId() {
        if (cachedShadowId == -1) {
            cachedShadowId = ResourceUtils.getIdentifier(ResourceType.ID, SHADOW_VIEW_ID_NAME);
        }
        return cachedShadowId;
    }

    private static int resolveTabBarId() {
        if (cachedTabBarId == -1) {
            cachedTabBarId = ResourceUtils.getIdentifier(ResourceType.ID, TAB_BAR_ID_NAME);
        }
        return cachedTabBarId;
    }

    private static boolean isNightMode(Context context) {
        int mask = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }

    private static final class DockController implements
            ViewTreeObserver.OnPreDrawListener,
            View.OnAttachStateChangeListener,
            Choreographer.FrameCallback {

        private final LiquidGlassCapsuleDrawable drawable;
        private WeakReference<Activity> activityRef = new WeakReference<>(null);
        private WeakReference<View> tabBarRef = new WeakReference<>(null);
        private ViewTreeObserver observedTree;
        private boolean attached;
        private boolean animScheduled;
        private boolean isRecordingBackdrop;

        private final List<View> visibleChildren = new ArrayList<>(6);
        private int selectedIndex = 0;
        private float animatedIndex = 0f;
        private float velocity = 0f;
        private float popProgress = 0f;
        private long pressLatchUntilMs = 0L;
        private long lastFrameNanos = 0L;
        private boolean initialized = false;

        DockController(Context context) {
            this.drawable = new LiquidGlassCapsuleDrawable(context, isNightMode(context));
        }

        void attach(@Nullable Activity activity, View tabBar) {
            if (activity != null) {
                activityRef = new WeakReference<>(activity);
            }
            View previous = tabBarRef.get();
            if (previous != tabBar) {
                detachTreeListeners(previous);
                tabBarRef = new WeakReference<>(tabBar);
                tabBar.addOnAttachStateChangeListener(this);
                attached = tabBar.isAttachedToWindow();
                if (attached) {
                    registerPreDraw(tabBar);
                }
            } else if (tabBar.isAttachedToWindow() && observedTree == null) {
                registerPreDraw(tabBar);
            }
        }

        void setBarColor(int color) {
            drawable.setDarkMode(isDarkColor(color));
        }

        void setStyle(GlassStyle style) {
            drawable.setStyle(style);
        }

        void onSelectionPulse() {
            pressLatchUntilMs = SystemClock.uptimeMillis() + 140L;
            scheduleAnim();
        }

        void syncSelectionImmediate(ViewGroup group) {
            collectVisibleChildren(group);
            int idx = findSelectedVisibleIndex();
            if (idx >= 0) {
                selectedIndex = idx;
                if (!initialized) {
                    animatedIndex = idx;
                    initialized = true;
                }
                updateSlotGeometry();
                scheduleAnim();
            }
        }

        @Override
        public void onViewAttachedToWindow(@NonNull View v) {
            attached = true;
            registerPreDraw(v);
            scheduleAnim();
        }

        @Override
        public void onViewDetachedFromWindow(@NonNull View v) {
            attached = false;
            detachPreDraw();
            cancelAnim();
        }

        @Override
        public boolean onPreDraw() {
            View tabBar = tabBarRef.get();
            if (tabBar == null || isRecordingBackdrop) return true;
            if (tabBar.getVisibility() != View.VISIBLE || tabBar.getAlpha() <= 0.01f) {
                return true;
            }
            if (tabBar instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) tabBar;
                collectVisibleChildren(group);
                int newSelected = findSelectedVisibleIndex();
                if (newSelected >= 0 && newSelected != selectedIndex) {
                    selectedIndex = newSelected;
                    if (!initialized) {
                        animatedIndex = newSelected;
                        initialized = true;
                    } else {
                        pressLatchUntilMs = Math.max(pressLatchUntilMs, SystemClock.uptimeMillis() + 120L);
                    }
                    scheduleAnim();
                } else if (anyChildPressed()) {
                    pressLatchUntilMs = SystemClock.uptimeMillis() + 120L;
                    scheduleAnim();
                }
                updateSlotGeometry();
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                isRecordingBackdrop = true;
                try {
                    drawable.recordBackdrop(activityRef.get(), tabBar);
                } finally {
                    isRecordingBackdrop = false;
                }
            }
            return true;
        }

        @Override
        public void doFrame(long frameTimeNanos) {
            animScheduled = false;
            View tabBar = tabBarRef.get();
            if (tabBar == null || !tabBar.isAttachedToWindow()) {
                lastFrameNanos = 0L;
                return;
            }
            float dt = lastFrameNanos == 0L
                    ? (1f / 60f)
                    : clamp((frameTimeNanos - lastFrameNanos) / 1_000_000_000f, 0.001f, 0.05f);
            lastFrameNanos = frameTimeNanos;

            if (tabBar instanceof ViewGroup) {
                collectVisibleChildren((ViewGroup) tabBar);
                int idx = findSelectedVisibleIndex();
                if (idx >= 0) selectedIndex = idx;
            }

            // Critically damped spring toward selectedIndex
            float targetIdx = selectedIndex;
            float stiffness = 240f;
            float damping = 24f;
            float accel = stiffness * (targetIdx - animatedIndex) - damping * velocity;
            velocity += accel * dt;
            animatedIndex += velocity * dt;

            boolean switching = anyChildPressed()
                    || SystemClock.uptimeMillis() < pressLatchUntilMs
                    || Math.abs(targetIdx - animatedIndex) > 0.03f;

            float targetPop = switching ? 1f : 0f;
            float popRate = 1f - (float) Math.exp(-18f * dt);
            popProgress += (targetPop - popProgress) * popRate;

            boolean settled = Math.abs(targetIdx - animatedIndex) < 0.002f
                    && Math.abs(velocity) < 0.01f
                    && Math.abs(targetPop - popProgress) < 0.004f;
            if (settled) {
                animatedIndex = targetIdx;
                velocity = 0f;
                popProgress = targetPop;
                lastFrameNanos = 0L;
            } else {
                scheduleAnim();
            }

            updateSlotGeometry();
            tabBar.invalidate();
        }

        private void registerPreDraw(View view) {
            detachPreDraw();
            ViewTreeObserver vto = view.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                vto.addOnPreDrawListener(this);
                observedTree = vto;
            }
        }

        private void detachPreDraw() {
            if (observedTree != null && observedTree.isAlive()) {
                observedTree.removeOnPreDrawListener(this);
            }
            observedTree = null;
        }

        private void detachTreeListeners(@Nullable View previous) {
            detachPreDraw();
            if (previous != null) {
                previous.removeOnAttachStateChangeListener(this);
            }
            cancelAnim();
        }

        private void scheduleAnim() {
            if (!animScheduled && attached) {
                animScheduled = true;
                Choreographer.getInstance().postFrameCallback(this);
            }
        }

        private void cancelAnim() {
            if (animScheduled) {
                animScheduled = false;
                Choreographer.getInstance().removeFrameCallback(this);
            }
            lastFrameNanos = 0L;
        }

        private void collectVisibleChildren(ViewGroup group) {
            visibleChildren.clear();
            int count = group.getChildCount();
            for (int i = 0; i < count; i++) {
                View child = group.getChildAt(i);
                if (child != null && child.getVisibility() == View.VISIBLE && child.getWidth() > 0) {
                    visibleChildren.add(child);
                }
            }
        }

        private int findSelectedVisibleIndex() {
            for (int i = 0; i < visibleChildren.size(); i++) {
                if (visibleChildren.get(i).isSelected()) return i;
            }
            return -1;
        }

        private boolean anyChildPressed() {
            for (int i = 0; i < visibleChildren.size(); i++) {
                if (visibleChildren.get(i).isPressed()) return true;
            }
            return false;
        }

        private void updateSlotGeometry() {
            if (visibleChildren.isEmpty()) {
                drawable.setSelectionState(false, 0f, 0f, 0f, 0f, 0f);
                return;
            }
            int maxIdx = visibleChildren.size() - 1;
            float clampedIdx = clamp(animatedIndex, 0f, (float) maxIdx);
            int low = (int) Math.floor(clampedIdx);
            int high = Math.min(maxIdx, low + 1);
            float frac = clampedIdx - low;

            View leftChild = visibleChildren.get(low);
            View rightChild = visibleChildren.get(high);
            float centerX = lerp(
                    leftChild.getLeft() + leftChild.getWidth() * 0.5f,
                    rightChild.getLeft() + rightChild.getWidth() * 0.5f,
                    frac
            );
            float slotWidth = lerp(leftChild.getWidth(), rightChild.getWidth(), frac);
            float[] jelly = computeJellyDeltas(animatedIndex, selectedIndex, velocity);
            drawable.setSelectionState(true, centerX, slotWidth, popProgress, jelly[0], jelly[1]);
        }

        private static float lerp(float a, float b, float t) {
            return a + (b - a) * t;
        }
    }

    static final class LiquidGlassCapsuleDrawable extends Drawable {
        private final float density;
        private boolean darkMode;
        private GlassStyle style = GlassStyle.FROSTED;

        private boolean hasSelection;
        private float selectionCenterX;
        private float selectionSlotWidth;
        private float popProgress;
        private float jellyWidthDelta;
        private float jellyHeightDelta;

        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bodyFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pillFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pillRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final RectF capsuleRect = new RectF();
        private final RectF pillRect = new RectF();
        private final Path capsulePath = new Path();
        private final Path pillPath = new Path();

        private int cachedRimWidth = -1;
        private int cachedRimHeight = -1;
        private boolean cachedRimDark;
        private GlassStyle cachedRimStyle;

        @Nullable
        private final Object renderBridge;

        LiquidGlassCapsuleDrawable(Context context, boolean initialDarkMode) {
            this.density = context.getResources().getDisplayMetrics().density;
            this.darkMode = initialDarkMode;
            this.rimStrokePaint.setStyle(Paint.Style.STROKE);
            this.pillRimPaint.setStyle(Paint.Style.STROKE);
            this.renderBridge = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? new Api29RenderBridge()
                    : null;
            updateStaticPaints();
        }

        void setDarkMode(boolean darkMode) {
            if (this.darkMode != darkMode) {
                this.darkMode = darkMode;
                cachedRimWidth = -1;
                updateStaticPaints();
                invalidateSelf();
            }
        }

        void setStyle(GlassStyle style) {
            if (this.style != style) {
                this.style = style;
                cachedRimWidth = -1;
                updateStaticPaints();
                invalidateSelf();
            }
        }

        void setSelectionState(
                boolean hasSelection,
                float centerX,
                float slotWidth,
                float popProgress,
                float jellyWidthDelta,
                float jellyHeightDelta
        ) {
            this.hasSelection = hasSelection;
            this.selectionCenterX = centerX;
            this.selectionSlotWidth = slotWidth;
            this.popProgress = popProgress;
            this.jellyWidthDelta = jellyWidthDelta;
            this.jellyHeightDelta = jellyHeightDelta;
        }

        @RequiresApi(Build.VERSION_CODES.Q)
        void recordBackdrop(@Nullable Activity activity, View tabBar) {
            if (renderBridge instanceof Api29RenderBridge) {
                Rect bounds = getBounds();
                if (bounds.isEmpty()) return;
                ((Api29RenderBridge) renderBridge).recordBackdrop(activity, tabBar, bounds);
            }
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;

            float w = bounds.width();
            float h = bounds.height();
            float radius = h * 0.5f;
            capsuleRect.set(bounds);
            capsulePath.reset();
            capsulePath.addRoundRect(capsuleRect, radius, radius, Path.Direction.CW);

            ensureDynamicGradients(bounds);

            // 1. Ambient soft shadow behind capsule
            shadowPaint.setShadowLayer(10f * density, 0f, 3f * density,
                    darkMode ? 0x66000000 : 0x26000000);
            canvas.drawRoundRect(capsuleRect, radius, radius, shadowPaint);

            // 2. Refracted / blurred / frosted capsule body
            boolean drewHardwareGlass = false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    && canvas.isHardwareAccelerated()
                    && renderBridge instanceof Api29RenderBridge) {
                drewHardwareGlass = ((Api29RenderBridge) renderBridge).drawCapsuleGlass(
                        canvas,
                        bounds,
                        radius,
                        style,
                        darkMode
                );
            }

            int save = canvas.save();
            canvas.clipPath(capsulePath);
            if (!drewHardwareGlass) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    bodyFillPaint.setShader(null);
                    int fallbackColor = darkMode
                            ? Color.argb(Math.round((0.58f + style.bodyTintAlpha) * 210f), 20, 24, 30)
                            : Color.argb(Math.round((0.58f + style.bodyTintAlpha) * 225f), 244, 247, 251);
                    bodyFillPaint.setColor(fallbackColor);
                }
                canvas.drawRect(capsuleRect, bodyFillPaint);
            } else {
                // Subtle adaptive glass wash so capsule stays legible over Reels SurfaceView
                int washColor = darkMode
                        ? Color.argb(Math.round(style.bodyTintAlpha * 210f), 18, 22, 28)
                        : Color.argb(Math.round(style.bodyTintAlpha * 230f), 255, 255, 255);
                bodyFillPaint.setShader(null);
                bodyFillPaint.setColor(washColor);
                canvas.drawRect(capsuleRect, bodyFillPaint);
            }
            canvas.restoreToCount(save);

            // 3. Specular liquid glass rim border
            canvas.drawRoundRect(capsuleRect, radius, radius, rimStrokePaint);

            // 4. Resting pill + popping liquid glass droplet
            if (hasSelection && selectionSlotWidth > 1f) {
                drawSelectionIndicator(canvas, bounds, radius);
            }
        }

        private void drawSelectionIndicator(Canvas canvas, Rect bounds, float capsuleRadius) {
            float pop = clamp(popProgress, 0f, 1.5f);
            float padY = 4f * density;
            float baseW = Math.max(selectionSlotWidth - 6f * density, 28f * density);
            float baseH = Math.max(bounds.height() - padY * 2f, 20f * density);
            float dropletW = baseW * (0.96f + Math.min(jellyWidthDelta, 0.14f) + 0.05f * pop);
            float dropletH = lerp(baseH, bounds.height() * 1.04f, clamp(pop, 0f, 1f))
                    * Math.max(0.95f, 1f + jellyHeightDelta * 0.25f);

            float minCenter = bounds.left + dropletW * 0.5f + 2f * density;
            float maxCenter = bounds.right - dropletW * 0.5f - 2f * density;
            float cx = minCenter <= maxCenter
                    ? clamp(selectionCenterX, minCenter, maxCenter)
                    : bounds.exactCenterX();
            float cy = bounds.exactCenterY();

            pillRect.set(
                    cx - dropletW * 0.5f,
                    cy - dropletH * 0.5f,
                    cx + dropletW * 0.5f,
                    cy + dropletH * 0.5f
            );
            float pillRadius = Math.min(dropletH * 0.5f, capsuleRadius);

            // Resting translucent pill
            int restSave = canvas.save();
            canvas.clipPath(capsulePath);
            canvas.drawRoundRect(pillRect, pillRadius, pillRadius, pillFillPaint);
            canvas.restoreToCount(restSave);

            // Popping refracted droplet (API 33+ AGSL refraction or frosted specular highlight)
            if (pop > 0.02f) {
                pillPath.reset();
                pillPath.addRoundRect(pillRect, pillRadius, pillRadius, Path.Direction.CW);
                boolean drewDroplet = false;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        && canvas.isHardwareAccelerated()
                        && renderBridge instanceof Api29RenderBridge) {
                    drewDroplet = ((Api29RenderBridge) renderBridge).drawDropletGlass(
                            canvas,
                            bounds,
                            pillRect,
                            pillRadius,
                            pop,
                            style,
                            darkMode
                    );
                }
                if (!drewDroplet) {
                    int alpha = Math.round(clamp(pop, 0f, 1f) * (darkMode ? 48f : 72f));
                    pillRimPaint.setColor(darkMode ? Color.argb(alpha, 255, 255, 255)
                            : Color.argb(alpha, 255, 255, 255));
                    pillRimPaint.setStrokeWidth(1.25f * density);
                    canvas.drawRoundRect(pillRect, pillRadius, pillRadius, pillRimPaint);
                }
            } else {
                pillRimPaint.setColor(darkMode ? 0x24FFFFFF : 0x220F172A);
                pillRimPaint.setStrokeWidth(0.8f * density);
                canvas.drawRoundRect(pillRect, pillRadius, pillRadius, pillRimPaint);
            }
        }

        private void updateStaticPaints() {
            shadowPaint.setColor(Color.TRANSPARENT);
            rimStrokePaint.setStrokeWidth(1f * density);
            pillFillPaint.setColor(darkMode ? 0x24FFFFFF : 0x1A0F172A);
        }

        private void ensureDynamicGradients(Rect bounds) {
            int w = bounds.width();
            int h = bounds.height();
            if (w == cachedRimWidth && h == cachedRimHeight
                    && darkMode == cachedRimDark && style == cachedRimStyle) {
                return;
            }
            cachedRimWidth = w;
            cachedRimHeight = h;
            cachedRimDark = darkMode;
            cachedRimStyle = style;

            float top = bounds.top;
            float bottom = bounds.bottom;

            int topRim = darkMode
                    ? Color.argb(Math.round(style.rim * 220f), 255, 255, 255)
                    : Color.argb(Math.round(style.rim * 190f), 255, 255, 255);
            int midRim = darkMode ? 0x16FFFFFF : 0x180F172A;
            int botRim = darkMode ? 0x44FFFFFF : 0x280F172A;

            rimStrokePaint.setShader(new LinearGradient(
                    0f, top, 0f, bottom,
                    new int[]{topRim, midRim, botRim},
                    new float[]{0f, 0.48f, 1f},
                    Shader.TileMode.CLAMP
            ));

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                int fillTop = darkMode
                        ? Color.argb(Math.round((0.55f + style.bodyTintAlpha) * 200f), 28, 32, 38)
                        : Color.argb(Math.round((0.55f + style.bodyTintAlpha) * 215f), 248, 250, 252);
                int fillBot = darkMode
                        ? Color.argb(Math.round((0.68f + style.bodyTintAlpha) * 210f), 16, 18, 22)
                        : Color.argb(Math.round((0.68f + style.bodyTintAlpha) * 225f), 236, 240, 245);
                bodyFillPaint.setShader(new LinearGradient(
                        0f, top, 0f, bottom,
                        fillTop, fillBot, Shader.TileMode.CLAMP
                ));
            }
        }

        @Override
        public void getOutline(@NonNull Outline outline) {
            Rect bounds = getBounds();
            if (!bounds.isEmpty()) {
                outline.setRoundRect(bounds, bounds.height() * 0.5f);
                outline.setAlpha(0f);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            bodyFillPaint.setAlpha(alpha);
            rimStrokePaint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            bodyFillPaint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        private static float lerp(float a, float b, float t) {
            return a + (b - a) * t;
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static final class Api29RenderBridge {
        private final RenderNode backdropNode = new RenderNode("PikoLiquidGlassBackdrop");
        private final RenderNode glassNode = new RenderNode("PikoLiquidGlassCapsule");
        private final RenderNode dropletInputNode = new RenderNode("PikoLiquidGlassDropletIn");
        private final RenderNode dropletNode = new RenderNode("PikoLiquidGlassDroplet");

        private final int[] capWindowLoc = new int[2];
        private final int[] parentWindowLoc = new int[2];
        private final List<View> ancestorChain = new ArrayList<>(12);
        private final Matrix matrixCache = new Matrix();

        private boolean hasBackdrop;
        private int backdropW;
        private int backdropH;

        @Nullable
        private final Object shaderBridge = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? new Api33ShaderBridge()
                : null;

        void recordBackdrop(@Nullable Activity activity, View tabBar, Rect capsuleBounds) {
            int w = capsuleBounds.width();
            int h = capsuleBounds.height();
            if (w <= 1 || h <= 1) {
                hasBackdrop = false;
                return;
            }

            ViewGroup contentRoot = findRootContainer(activity, tabBar);
            if (contentRoot == null) {
                hasBackdrop = false;
                return;
            }

            ancestorChain.clear();
            View cursor = tabBar;
            while (cursor != null) {
                ancestorChain.add(cursor);
                if (cursor == contentRoot) break;
                ViewParent p = cursor.getParent();
                cursor = p instanceof View ? (View) p : null;
            }
            if (ancestorChain.isEmpty() || ancestorChain.get(ancestorChain.size() - 1) != contentRoot) {
                hasBackdrop = false;
                return;
            }

            tabBar.getLocationInWindow(capWindowLoc);
            int capWinX = capWindowLoc[0] + capsuleBounds.left;
            int capWinY = capWindowLoc[1] + capsuleBounds.top;

            backdropW = w;
            backdropH = h;
            backdropNode.setPosition(0, 0, w, h);
            Canvas rc = backdropNode.beginRecording(w, h);
            try {
                // Draw window background fallback color first so transparent areas aren't undefined
                int gradientId = resolveGradientId();
                int shadowId = resolveShadowId();

                for (int k = ancestorChain.size() - 1; k >= 1; k--) {
                    View rootView = ancestorChain.get(k);
                    if (!(rootView instanceof ViewGroup)) continue;
                    ViewGroup parent = (ViewGroup) rootView;
                    View branch = ancestorChain.get(k - 1);

                    parent.getLocationInWindow(parentWindowLoc);
                    int baseDx = parentWindowLoc[0] - capWinX;
                    int baseDy = parentWindowLoc[1] - capWinY;

                    if (parent.getBackground() != null) {
                        rc.save();
                        rc.translate(baseDx, baseDy);
                        parent.getBackground().draw(rc);
                        rc.restore();
                    }

                    int childCount = parent.getChildCount();
                    for (int i = 0; i < childCount; i++) {
                        View sibling = parent.getChildAt(i);
                        if (sibling == branch) break;
                        if (sibling == null || sibling.getVisibility() != View.VISIBLE) continue;
                        if (sibling.getAlpha() <= 0.01f) continue;
                        int sid = sibling.getId();
                        if ((gradientId != 0 && sid == gradientId)
                                || (shadowId != 0 && sid == shadowId)) {
                            continue;
                        }

                        rc.save();
                        rc.translate(
                                baseDx + sibling.getLeft() - parent.getScrollX(),
                                baseDy + sibling.getTop() - parent.getScrollY()
                        );
                        Matrix m = sibling.getMatrix();
                        if (!m.isIdentity()) {
                            matrixCache.set(m);
                            rc.concat(matrixCache);
                        }
                        rc.clipRect(0, 0, sibling.getWidth(), sibling.getHeight());
                        sibling.draw(rc);
                        rc.restore();
                    }
                }
                hasBackdrop = true;
            } catch (Throwable ignored) {
                hasBackdrop = false;
            } finally {
                backdropNode.endRecording();
            }
        }

        boolean drawCapsuleGlass(
                Canvas canvas,
                Rect bounds,
                float radiusPx,
                GlassStyle style,
                boolean darkMode
        ) {
            if (!hasBackdrop || backdropW != bounds.width() || backdropH != bounds.height()) {
                return false;
            }
            glassNode.setPosition(0, 0, backdropW, backdropH);
            Canvas gc = glassNode.beginRecording(backdropW, backdropH);
            try {
                gc.drawRenderNode(backdropNode);
            } finally {
                glassNode.endRecording();
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shaderBridge instanceof Api33ShaderBridge) {
                RenderEffect effect = ((Api33ShaderBridge) shaderBridge).createCapsuleEffect(
                        backdropW, backdropH, radiusPx, style.frost, style.rim, darkMode
                );
                if (effect != null) {
                    glassNode.setRenderEffect(effect);
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                float blurPx = 4f + 22f * style.frost;
                glassNode.setRenderEffect(Api31BlurBridge.createBlur(blurPx));
            }

            int save = canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.drawRenderNode(glassNode);
            canvas.restoreToCount(save);
            return true;
        }

        boolean drawDropletGlass(
                Canvas canvas,
                Rect capsuleBounds,
                RectF pillRect,
                float pillRadius,
                float popProgress,
                GlassStyle style,
                boolean darkMode
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                    || !(shaderBridge instanceof Api33ShaderBridge)
                    || !hasBackdrop) {
                return false;
            }
            int dw = Math.max(2, Math.round(pillRect.width()));
            int dh = Math.max(2, Math.round(pillRect.height()));
            float expandP = clamp(0.35f + 0.65f * popProgress, 0f, 1f);
            float offsetX = capsuleBounds.left - pillRect.left;
            float offsetY = capsuleBounds.top - pillRect.top;

            dropletInputNode.setPosition(0, 0, dw, dh);
            Canvas dc = dropletInputNode.beginRecording(dw, dh);
            try {
                dc.save();
                dc.translate(offsetX, offsetY);
                dc.drawRenderNode(backdropNode);
                float scaleY = 1f - 0.18f * expandP;
                dc.scale(1f, scaleY, dw * 0.5f - offsetX, dh * 0.5f - offsetY);
                dc.drawRenderNode(glassNode);
                dc.restore();
            } finally {
                dropletInputNode.endRecording();
            }

            dropletNode.setPosition(0, 0, dw, dh);
            Canvas out = dropletNode.beginRecording(dw, dh);
            try {
                out.drawRenderNode(dropletInputNode);
            } finally {
                dropletNode.endRecording();
            }

            RenderEffect effect = ((Api33ShaderBridge) shaderBridge).createDropletEffect(
                    dw, dh, pillRadius, expandP, style.frost * 0.14f, style.rim, darkMode
            );
            if (effect == null) return false;
            dropletNode.setRenderEffect(effect);

            int save = canvas.save();
            canvas.translate(pillRect.left, pillRect.top);
            canvas.drawRenderNode(dropletNode);
            canvas.restoreToCount(save);
            return true;
        }

        @Nullable
        private static ViewGroup findRootContainer(@Nullable Activity activity, View tabBar) {
            if (activity != null) {
                View content = activity.findViewById(android.R.id.content);
                if (content instanceof ViewGroup) return (ViewGroup) content;
            }
            View root = tabBar.getRootView();
            if (root != null) {
                View content = root.findViewById(android.R.id.content);
                if (content instanceof ViewGroup) return (ViewGroup) content;
                if (root instanceof ViewGroup) return (ViewGroup) root;
            }
            return null;
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static final class Api31BlurBridge {
        static RenderEffect createBlur(float radiusPx) {
            return RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP);
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static final class Api33ShaderBridge {
        @Nullable
        private final RuntimeShader capsuleShader = compileShader();
        @Nullable
        private final RuntimeShader dropletShader = compileShader();

        @Nullable
        private static RuntimeShader compileShader() {
            try {
                return new RuntimeShader(LIQUID_GLASS_REFRACTION_AGSL);
            } catch (Throwable t) {
                Logger.printException(() -> "LiquidGlassDock: failed compiling AGSL shader", t);
                return null;
            }
        }

        @Nullable
        RenderEffect createCapsuleEffect(
                int width,
                int height,
                float radiusPx,
                float frost,
                float rim,
                boolean darkMode
        ) {
            if (capsuleShader == null) return null;
            applyUniforms(capsuleShader, width, height, radiusPx, 0f, frost, rim, 0f, darkMode);
            return RenderEffect.createRuntimeShaderEffect(capsuleShader, "contents");
        }

        @Nullable
        RenderEffect createDropletEffect(
                int width,
                int height,
                float radiusPx,
                float expandProgress,
                float frost,
                float rim,
                boolean darkMode
        ) {
            if (dropletShader == null) return null;
            applyUniforms(dropletShader, width, height, radiusPx, expandProgress, frost, rim, 0.25f, darkMode);
            return RenderEffect.createRuntimeShaderEffect(dropletShader, "contents");
        }

        private static void applyUniforms(
                RuntimeShader shader,
                int width,
                int height,
                float radiusPx,
                float expandProgress,
                float frost,
                float rim,
                float flat,
                boolean darkMode
        ) {
            shader.setFloatUniform("uSize", (float) width, (float) height);
            shader.setFloatUniform("uRadius", radiusPx);
            shader.setFloatUniform("uAccent", 1f, 1f, 1f, 1f);
            shader.setFloatUniform("uExpand", expandProgress);
            shader.setFloatUniform("uFrost", clamp(frost, 0f, 1f));
            shader.setFloatUniform("uRim", clamp(rim, 0f, 1f));
            shader.setFloatUniform("uFlat", clamp(flat, 0f, 1f));
            if (darkMode) {
                shader.setFloatUniform("uInk", 1f, 1f, 1f, 1f);
            } else {
                shader.setFloatUniform("uInk", 0.12f, 0.15f, 0.21f, 1f);
            }
        }
    }
}
