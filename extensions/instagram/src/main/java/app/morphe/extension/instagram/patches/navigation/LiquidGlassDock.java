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
import android.view.SurfaceView;
import android.view.TextureView;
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
import java.util.Locale;
import java.util.WeakHashMap;

import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;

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

    static final class GlassConfig {
        final int heightPercent;
        final int maxWidthPercent;
        final int buttonSpacingDp;
        final int frostPercent;
        final int rimPercent;

        GlassConfig(
                int heightPercent,
                int maxWidthPercent,
                int buttonSpacingDp,
                int frostPercent,
                int rimPercent
        ) {
            this.heightPercent = clampInt(heightPercent, 80, 135);
            this.maxWidthPercent = clampInt(maxWidthPercent, 65, 100);
            this.buttonSpacingDp = clampInt(buttonSpacingDp, 0, 24);
            this.frostPercent = clampInt(frostPercent, 0, 100);
            this.rimPercent = clampInt(rimPercent, 0, 100);
        }

        float frost() {
            return frostPercent / 100f;
        }

        float rim() {
            return rimPercent / 100f;
        }

        int signature() {
            int h = heightPercent;
            h = 31 * h + maxWidthPercent;
            h = 31 * h + buttonSpacingDp;
            h = 31 * h + frostPercent;
            h = 31 * h + rimPercent;
            return h;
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
            DockController controller = getOrCreateController(tabBar);
            controller.captureBaselineIfNeeded(tabBar);
            controller.attach(activity, tabBar);
            controller.applyConfigAndLayout(tabBar, readConfig());
            tabBar.setElevation(0f);
            stripExistingTabItemPills(tabBar, controller);
        } catch (Throwable t) {
            Logger.printException(() -> "LiquidGlassDock: onFloatingTabBarStyled failed", t);
        }
    }

    public static void refreshAllControllers() {
        GlassConfig config = readConfig();
        for (View view : new ArrayList<>(CONTROLLERS.keySet())) {
            DockController controller = CONTROLLERS.get(view);
            if (view != null && controller != null) {
                view.post(() -> {
                    if (view.isAttachedToWindow()) {
                        controller.applyConfigAndLayout(view, config);
                        view.invalidate();
                    }
                });
            }
        }
    }

    public static boolean shouldSuppressFloatingGradient() {
        return Pref.liquidGlassDock();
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

    static GlassConfig readConfig() {
        return new GlassConfig(
                Pref.liquidGlassDockHeightPercent(),
                Pref.liquidGlassDockMaxWidthPercent(),
                Pref.liquidGlassDockButtonSpacingDp(),
                Pref.liquidGlassDockFrostPercent(),
                Pref.liquidGlassDockRimPercent()
        );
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

    static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    @Nullable
    private static Activity unwrapActivity(@Nullable Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    private static boolean isFloatingStyleTagged(View tabBar) {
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

    private static boolean isReelsChildView(@Nullable View child) {
        if (child == null) return false;
        CharSequence desc = child.getContentDescription();
        if (desc != null) {
            String lower = desc.toString().toLowerCase(Locale.US);
            if (lower.contains("reel") || lower.contains("clips")) {
                return true;
            }
        }
        Object tag = child.getTag();
        if (tag != null) {
            String lower = tag.toString().toLowerCase(Locale.US);
            return lower.contains("reel") || lower.contains("clips");
        }
        return false;
    }

    private static final class DockController implements
            ViewTreeObserver.OnPreDrawListener,
            View.OnAttachStateChangeListener,
            Choreographer.FrameCallback {

        private final float density;
        private final LiquidGlassCapsuleDrawable drawable;
        private WeakReference<Activity> activityRef = new WeakReference<>(null);
        private WeakReference<View> tabBarRef = new WeakReference<>(null);
        private ViewTreeObserver observedTree;
        private boolean attached;
        private boolean animScheduled;
        private boolean isRecordingBackdrop;

        private boolean hasBaseline;
        private final Rect baseInsets = new Rect();
        private int basePadL;
        private int basePadT;
        private int basePadR;
        private int basePadB;
        private int baseTabBarHeight;
        private int lastAppliedConfigSig = Integer.MIN_VALUE;
        private int lastAppliedParentWidth = -1;
        private int lastSpacingChildCount = -1;

        private final List<View> visibleChildren = new ArrayList<>(6);
        private int selectedIndex = 0;
        private float animatedIndex = 0f;
        private float indexVelocity = 0f;
        private float smoothVelocity = 0f;

        private float popProgress = 0f;
        private float popVelocity = 0f;
        private float expandProgress = 0f;
        private float expandVelocity = 0f;
        private float reelsFrostBlend = 0f;
        private boolean reelsActive = false;

        private long pressLatchUntilMs = 0L;
        private long lastFrameNanos = 0L;
        private boolean initialized = false;

        DockController(Context context) {
            this.density = context.getResources().getDisplayMetrics().density;
            this.drawable = new LiquidGlassCapsuleDrawable(context, isNightMode(context));
        }

        void captureBaselineIfNeeded(View tabBar) {
            if (hasBaseline && isLiquidGlassBackground(tabBar)) {
                return;
            }
            baseInsets.set(extractInsets(tabBar.getBackground()));
            basePadL = tabBar.getPaddingLeft();
            basePadT = tabBar.getPaddingTop();
            basePadR = tabBar.getPaddingRight();
            basePadB = tabBar.getPaddingBottom();
            ViewGroup.LayoutParams lp = tabBar.getLayoutParams();
            baseTabBarHeight = lp != null && lp.height > 0 ? lp.height : tabBar.getHeight();
            if (baseTabBarHeight <= 0) {
                baseTabBarHeight = Math.round(60f * density) + baseInsets.top + baseInsets.bottom;
            }
            hasBaseline = true;
            lastAppliedConfigSig = Integer.MIN_VALUE;
        }

        void attach(@Nullable Activity activity, View tabBar) {
            if (activity != null) {
                activityRef = new WeakReference<>(activity);
            }
            disableClippingForPop(tabBar);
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

        private static void disableClippingForPop(View tabBar) {
            if (tabBar instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) tabBar;
                group.setClipChildren(false);
                group.setClipToPadding(false);
            }
            ViewParent parent = tabBar.getParent();
            if (parent instanceof ViewGroup) {
                ViewGroup parentGroup = (ViewGroup) parent;
                parentGroup.setClipChildren(false);
                parentGroup.setClipToPadding(false);
            }
        }

        void applyConfigAndLayout(View tabBar, GlassConfig config) {
            if (!hasBaseline) {
                captureBaselineIfNeeded(tabBar);
            }
            disableClippingForPop(tabBar);
            drawable.setConfig(config);

            int parentWidth = resolveContainerWidth(tabBar);
            int childCount = tabBar instanceof ViewGroup ? ((ViewGroup) tabBar).getChildCount() : 0;
            int sig = config.signature();
            if (isLiquidGlassBackground(tabBar)
                    && sig == lastAppliedConfigSig
                    && parentWidth == lastAppliedParentWidth
                    && childCount == lastSpacingChildCount) {
                return;
            }
            lastAppliedConfigSig = sig;
            lastAppliedParentWidth = parentWidth;
            lastSpacingChildCount = childCount;

            int baseCapH = Math.max(1, baseTabBarHeight - baseInsets.top - baseInsets.bottom);
            int scaledCapH = Math.max(
                    Math.round(40f * density),
                    Math.round(baseCapH * (config.heightPercent / 100f))
            );
            int deltaH = scaledCapH - baseCapH;
            int newBarH = scaledCapH + baseInsets.top + baseInsets.bottom;

            int baseCapW = Math.max(1, parentWidth - baseInsets.left - baseInsets.right);
            int targetCapW = Math.round(baseCapW * (config.maxWidthPercent / 100f));
            int extraMarginX = Math.max(0, (baseCapW - targetCapW) / 2);

            int spacingDeltaDp = config.buttonSpacingDp - 5;
            int tightenPadX = spacingDeltaDp < 0
                    ? Math.round((-spacingDeltaDp) * density * 1.4f)
                    : 0;
            int halfGapPx = spacingDeltaDp > 0
                    ? Math.round(spacingDeltaDp * 0.5f * density)
                    : 0;

            InsetDrawable wrapped = new InsetDrawable(
                    drawable,
                    baseInsets.left + extraMarginX,
                    baseInsets.top,
                    baseInsets.right + extraMarginX,
                    baseInsets.bottom
            );

            // setBackground resets View padding to the Drawable's padding, so restore Instagram's
            // vertical centering padding immediately afterward.
            tabBar.setBackground(wrapped);
            int newPadL = basePadL + extraMarginX + tightenPadX;
            int newPadR = basePadR + extraMarginX + tightenPadX;
            int newPadB = Math.max(baseInsets.bottom, basePadB + Math.round(deltaH * 0.5f));
            tabBar.setPadding(newPadL, basePadT, newPadR, newPadB);

            ViewGroup.LayoutParams lp = tabBar.getLayoutParams();
            if (lp != null && lp.height != newBarH) {
                lp.height = newBarH;
                tabBar.setLayoutParams(lp);
            }

            if (tabBar instanceof ViewGroup) {
                applyChildSpacing((ViewGroup) tabBar, halfGapPx, targetCapW);
            }
        }

        private static int resolveContainerWidth(View tabBar) {
            ViewParent p = tabBar.getParent();
            if (p instanceof View && ((View) p).getWidth() > 0) {
                return ((View) p).getWidth();
            }
            return tabBar.getResources().getDisplayMetrics().widthPixels;
        }

        private void applyChildSpacing(ViewGroup group, int halfGapPx, int targetCapW) {
            int count = group.getChildCount();
            if (count <= 1) return;
            int maxSafeHalfGap = Math.max(0, (targetCapW / Math.max(1, count) - Math.round(32f * density)) / 2);
            int appliedHalfGap = Math.min(halfGapPx, maxSafeHalfGap);
            for (int i = 0; i < count; i++) {
                View child = group.getChildAt(i);
                if (child == null) continue;
                ViewGroup.LayoutParams clp = child.getLayoutParams();
                if (clp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) clp;
                    int leftM = (i == 0) ? 0 : appliedHalfGap;
                    int rightM = (i == count - 1) ? 0 : appliedHalfGap;
                    if (mlp.leftMargin != leftM || mlp.rightMargin != rightM) {
                        mlp.leftMargin = leftM;
                        mlp.rightMargin = rightM;
                        child.setLayoutParams(mlp);
                    }
                }
            }
        }

        void setBarColor(int color) {
            drawable.setDarkMode(isDarkColor(color));
        }

        void onSelectionPulse() {
            pressLatchUntilMs = SystemClock.uptimeMillis() + 135L;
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
            disableClippingForPop(v);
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
            applyConfigAndLayout(tabBar, readConfig());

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
                        pressLatchUntilMs = Math.max(pressLatchUntilMs, SystemClock.uptimeMillis() + 135L);
                    }
                    scheduleAnim();
                } else if (anyChildPressed()) {
                    pressLatchUntilMs = Math.max(pressLatchUntilMs, SystemClock.uptimeMillis() + 135L);
                    scheduleAnim();
                }
                updateSlotGeometry();
            }

            boolean detectedReels = false;
            if (selectedIndex >= 0 && selectedIndex < visibleChildren.size()) {
                detectedReels = isReelsChildView(visibleChildren.get(selectedIndex));
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                isRecordingBackdrop = true;
                try {
                    boolean surfaceBehind = drawable.recordBackdrop(activityRef.get(), tabBar);
                    detectedReels = detectedReels || surfaceBehind;
                } finally {
                    isRecordingBackdrop = false;
                }
            }
            if (detectedReels != reelsActive) {
                reelsActive = detectedReels;
                scheduleAnim();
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

            // Compose spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow = 400f)
            float targetIdx = selectedIndex;
            float idxStiffness = 400f;
            float idxDamping = 31.2f; // 2 * 0.78 * sqrt(400)
            float prevIndex = animatedIndex;
            float idxAccel = idxStiffness * (targetIdx - animatedIndex) - idxDamping * indexVelocity;
            indexVelocity += idxAccel * dt;
            animatedIndex += indexVelocity * dt;

            float instantaneous = (animatedIndex - prevIndex) / dt;
            float nextSmooth = smoothVelocity * 0.55f + instantaneous * 0.45f;
            smoothVelocity = Math.abs(nextSmooth) < 0.06f ? 0f : nextSmooth;

            boolean switching = anyChildPressed()
                    || SystemClock.uptimeMillis() < pressLatchUntilMs
                    || Math.abs(targetIdx - animatedIndex) > 0.03f;

            float targetPop = switching ? 1f : 0f;
            float popStiffness = 380f;
            float popDamping = 30.4f; // 2 * 0.78 * sqrt(380)

            float popAccel = popStiffness * (targetPop - popProgress) - popDamping * popVelocity;
            popVelocity += popAccel * dt;
            popProgress += popVelocity * dt;

            float expAccel = popStiffness * (targetPop - expandProgress) - popDamping * expandVelocity;
            expandVelocity += expAccel * dt;
            expandProgress += expandVelocity * dt;

            float targetReels = reelsActive ? 1f : 0f;
            float reelsRate = 1f - (float) Math.exp(-10f * dt);
            reelsFrostBlend += (targetReels - reelsFrostBlend) * reelsRate;

            boolean settled = Math.abs(targetIdx - animatedIndex) < 0.002f
                    && Math.abs(indexVelocity) < 0.01f
                    && Math.abs(targetPop - popProgress) < 0.003f
                    && Math.abs(popVelocity) < 0.01f
                    && Math.abs(targetPop - expandProgress) < 0.003f
                    && Math.abs(expandVelocity) < 0.01f
                    && Math.abs(targetReels - reelsFrostBlend) < 0.005f;
            if (settled) {
                animatedIndex = targetIdx;
                indexVelocity = 0f;
                smoothVelocity = 0f;
                popProgress = targetPop;
                popVelocity = 0f;
                expandProgress = targetPop;
                expandVelocity = 0f;
                reelsFrostBlend = targetReels;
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
                drawable.setSelectionState(false, 0f, 0f, 0f, 0f, 0f, 0f, reelsFrostBlend);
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
            float[] jelly = computeJellyDeltas(animatedIndex, selectedIndex, smoothVelocity);

            float clampedExpand = clamp(expandProgress, 0f, 1.15f);
            for (int i = 0; i < visibleChildren.size(); i++) {
                View child = visibleChildren.get(i);
                float dist = Math.abs(animatedIndex - i);
                float inLens = clamp(1f - dist / 0.65f, 0f, 1f);
                float itemScale = 1f + 0.10f * clampedExpand * inLens;
                if (Math.abs(child.getScaleX() - itemScale) > 0.001f) {
                    child.setScaleX(itemScale);
                    child.setScaleY(itemScale);
                }
            }

            drawable.setSelectionState(
                    true,
                    centerX,
                    slotWidth,
                    popProgress,
                    expandProgress,
                    jelly[0],
                    jelly[1],
                    reelsFrostBlend
            );
        }

        private static float lerp(float a, float b, float t) {
            return a + (b - a) * t;
        }
    }

    static final class LiquidGlassCapsuleDrawable extends Drawable {
        private final float density;
        private boolean darkMode;
        private GlassConfig config = new GlassConfig(100, 100, 5, 50, 0);

        private boolean hasSelection;
        private float selectionCenterX;
        private float selectionSlotWidth;
        private float popProgress;
        private float expandProgress;
        private float jellyWidthDelta;
        private float jellyHeightDelta;
        private float reelsFrostBlend;

        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bodyFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint reelsFrostSheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pillFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final RectF capsuleRect = new RectF();
        private final RectF pillRect = new RectF();
        private final Path capsulePath = new Path();

        private int cachedRimWidth = -1;
        private int cachedRimHeight = -1;
        private boolean cachedRimDark;
        private int cachedRimSig = Integer.MIN_VALUE;

        @Nullable
        private final Object renderBridge;

        LiquidGlassCapsuleDrawable(Context context, boolean initialDarkMode) {
            this.density = context.getResources().getDisplayMetrics().density;
            this.darkMode = initialDarkMode;
            this.rimStrokePaint.setStyle(Paint.Style.STROKE);
            this.renderBridge = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? new Api29RenderBridge()
                    : null;
            updateStaticPaints();
        }

        @Override
        public boolean getPadding(@NonNull Rect padding) {
            padding.set(0, 0, 0, 0);
            return false;
        }

        void setDarkMode(boolean darkMode) {
            if (this.darkMode != darkMode) {
                this.darkMode = darkMode;
                cachedRimWidth = -1;
                updateStaticPaints();
                invalidateSelf();
            }
        }

        void setConfig(GlassConfig config) {
            if (this.config.signature() != config.signature()) {
                this.config = config;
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
                float expandProgress,
                float jellyWidthDelta,
                float jellyHeightDelta,
                float reelsFrostBlend
        ) {
            this.hasSelection = hasSelection;
            this.selectionCenterX = centerX;
            this.selectionSlotWidth = slotWidth;
            this.popProgress = popProgress;
            this.expandProgress = expandProgress;
            this.jellyWidthDelta = jellyWidthDelta;
            this.jellyHeightDelta = jellyHeightDelta;
            this.reelsFrostBlend = clamp(reelsFrostBlend, 0f, 1f);
        }

        @RequiresApi(Build.VERSION_CODES.Q)
        boolean recordBackdrop(@Nullable Activity activity, View tabBar) {
            if (renderBridge instanceof Api29RenderBridge) {
                Rect bounds = getBounds();
                if (bounds.isEmpty()) return false;
                return ((Api29RenderBridge) renderBridge).recordBackdrop(activity, tabBar, bounds);
            }
            return false;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;

            float radius = bounds.height() * 0.5f;
            float capsuleScale = 1f + 0.03f * clamp(expandProgress, 0f, 1.15f);
            float cx = bounds.exactCenterX();
            float cy = bounds.exactCenterY();

            capsuleRect.set(bounds);
            capsulePath.reset();
            capsulePath.addRoundRect(capsuleRect, radius, radius, Path.Direction.CW);

            ensureDynamicGradients(bounds);

            float baseFrost = config.frost();
            float effectiveFrost = lerp(baseFrost, Math.max(baseFrost, 0.86f), reelsFrostBlend);
            float rimBrightness = config.rim();

            int popSave = canvas.save();
            if (Math.abs(capsuleScale - 1f) > 0.0005f) {
                canvas.scale(capsuleScale, capsuleScale, cx, cy);
            }

            // 1. Soft ambient shadow behind capsule
            shadowPaint.setShadowLayer(10f * density, 0f, 3f * density,
                    darkMode ? 0x55000000 : 0x22000000);
            canvas.drawRoundRect(capsuleRect, radius, radius, shadowPaint);

            // 2. Refracted / blurred capsule body + resting selection pill inside glassNode
            boolean drewHardwareGlass = false;
            computeRestingPillRect(bounds);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    && canvas.isHardwareAccelerated()
                    && renderBridge instanceof Api29RenderBridge) {
                drewHardwareGlass = ((Api29RenderBridge) renderBridge).drawCapsuleGlass(
                        canvas,
                        bounds,
                        radius,
                        effectiveFrost,
                        rimBrightness,
                        darkMode,
                        hasSelection && selectionSlotWidth > 1f ? pillRect : null,
                        pillFillPaint.getColor()
                );
            }

            int clipSave = canvas.save();
            canvas.clipPath(capsulePath);
            if (!drewHardwareGlass) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    bodyFillPaint.setShader(null);
                    int alpha = Math.round((0.52f + 0.34f * effectiveFrost) * 215f);
                    int fallbackColor = darkMode
                            ? Color.argb(alpha, 22, 26, 33)
                            : Color.argb(alpha, 244, 247, 251);
                    bodyFillPaint.setColor(fallbackColor);
                }
                canvas.drawRect(capsuleRect, bodyFillPaint);
                if (hasSelection && selectionSlotWidth > 1f) {
                    float restRadius = Math.min(pillRect.height() * 0.5f, radius);
                    canvas.drawRoundRect(pillRect, restRadius, restRadius, pillFillPaint);
                }
            } else {
                // Subtle glass readability wash + automatic frosted dark glass in Reels (over SurfaceView)
                float normalWash = darkMode ? (0.08f + 0.14f * effectiveFrost) : (0.08f + 0.16f * effectiveFrost);
                float reelsWash = darkMode ? 0.68f : 0.72f;
                float wash = lerp(normalWash, Math.max(normalWash, reelsWash), reelsFrostBlend);
                int washAlpha = Math.round(clamp(wash, 0f, 0.85f) * 255f);
                int washColor = darkMode
                        ? Color.argb(washAlpha, 34, 39, 48)
                        : Color.argb(washAlpha, 244, 247, 252);
                bodyFillPaint.setShader(null);
                bodyFillPaint.setColor(washColor);
                canvas.drawRect(capsuleRect, bodyFillPaint);

                if (reelsFrostBlend > 0.02f) {
                    reelsFrostSheenPaint.setAlpha(Math.round(reelsFrostBlend * 255f));
                    canvas.drawRect(capsuleRect, reelsFrostSheenPaint);
                }
            }
            canvas.restoreToCount(clipSave);

            // 3. Specular outer capsule rim ONLY when rimBrightness > 0 (default is 0)
            if (rimBrightness > 0.005f) {
                canvas.drawRoundRect(capsuleRect, radius, radius, rimStrokePaint);
            }

            canvas.restoreToCount(popSave);

            // 4. Popping rectangular-oval switch glass slab (overflows above & below capsule, NO rim!)
            float pop = clamp(popProgress, 0f, 1.5f);
            if (hasSelection && selectionSlotWidth > 1f && pop > 0.02f) {
                drawSelectionDroplet(canvas, bounds, baseFrost, pop);
            }
        }

        private void computeRestingPillRect(Rect bounds) {
            float padY = 4f * density;
            float w = Math.max(selectionSlotWidth - 6f * density, 28f * density);
            float h = Math.max(bounds.height() - padY * 2f, 20f * density);
            float minCenter = bounds.left + w * 0.5f + 2f * density;
            float maxCenter = bounds.right - w * 0.5f - 2f * density;
            float cx = minCenter <= maxCenter
                    ? clamp(selectionCenterX, minCenter, maxCenter)
                    : bounds.exactCenterX();
            float cy = bounds.exactCenterY();
            pillRect.set(cx - w * 0.5f, cy - h * 0.5f, cx + w * 0.5f, cy + h * 0.5f);
        }

        private void drawSelectionDroplet(Canvas canvas, Rect bounds, float baseFrost, float pop) {
            float dropletW = selectionSlotWidth * (0.96f + Math.min(jellyWidthDelta, 0.12f) + 0.04f * pop);
            float dropletH = bounds.height() * (0.94f + 0.30f * pop)
                    * Math.max(0.95f, 1f + jellyHeightDelta * 0.25f);
            float dropletCornerDp = clamp((dropletH / density) * 0.38f, 22f, 28f);
            float dropletRadius = dropletCornerDp * density;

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

            float slabAlpha = clamp(pop * 1.15f, 0f, 1f);
            boolean drewDroplet = false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    && canvas.isHardwareAccelerated()
                    && renderBridge instanceof Api29RenderBridge) {
                drewDroplet = ((Api29RenderBridge) renderBridge).drawDropletGlass(
                        canvas,
                        bounds,
                        pillRect,
                        dropletRadius,
                        pop,
                        slabAlpha,
                        baseFrost,
                        darkMode
                );
            }
            if (!drewDroplet) {
                int fillAlpha = Math.round(slabAlpha * (darkMode ? 44f : 56f));
                pillFillPaint.setColor(Color.argb(fillAlpha, 255, 255, 255));
                canvas.drawRoundRect(pillRect, dropletRadius, dropletRadius, pillFillPaint);
                pillFillPaint.setColor(darkMode ? 0x1FFFFFFF : 0x160F172A);
            }
        }

        private void updateStaticPaints() {
            shadowPaint.setColor(Color.TRANSPARENT);
            rimStrokePaint.setStrokeWidth(1f * density);
            pillFillPaint.setColor(darkMode ? 0x1FFFFFFF : 0x160F172A);
        }

        private void ensureDynamicGradients(Rect bounds) {
            int w = bounds.width();
            int h = bounds.height();
            int sig = config.signature();
            if (w == cachedRimWidth && h == cachedRimHeight
                    && darkMode == cachedRimDark && sig == cachedRimSig) {
                return;
            }
            cachedRimWidth = w;
            cachedRimHeight = h;
            cachedRimDark = darkMode;
            cachedRimSig = sig;

            float top = bounds.top;
            float bottom = bounds.bottom;

            float rim = config.rim();
            int topRim = Color.argb(Math.round(rim * 255f), 255, 255, 255);
            int midRim = Color.argb(Math.round(rim * 0.28f * 255f), 255, 255, 255);
            int botRim = Color.argb(Math.round(rim * 0.62f * 255f), 255, 255, 255);

            rimStrokePaint.setShader(new LinearGradient(
                    0f, top, 0f, bottom,
                    new int[]{topRim, midRim, botRim},
                    new float[]{0f, 0.48f, 1f},
                    Shader.TileMode.CLAMP
            ));

            reelsFrostSheenPaint.setShader(new LinearGradient(
                    0f, top, 0f, bottom,
                    new int[]{darkMode ? 0x16FFFFFF : 0x26FFFFFF, darkMode ? 0x04FFFFFF : 0x0CFFFFFF},
                    null,
                    Shader.TileMode.CLAMP
            ));

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                float frost = config.frost();
                int fillTop = darkMode
                        ? Color.argb(Math.round((0.55f + 0.30f * frost) * 200f), 28, 32, 38)
                        : Color.argb(Math.round((0.55f + 0.30f * frost) * 215f), 248, 250, 252);
                int fillBot = darkMode
                        ? Color.argb(Math.round((0.68f + 0.25f * frost) * 210f), 16, 18, 22)
                        : Color.argb(Math.round((0.68f + 0.25f * frost) * 225f), 236, 240, 245);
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
        private final int[] scanWindowLoc = new int[2];
        private final List<View> ancestorChain = new ArrayList<>(12);
        private final Matrix matrixCache = new Matrix();
        private final Paint restingPillNodePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private boolean hasBackdrop;
        private int backdropW;
        private int backdropH;

        @Nullable
        private final Object shaderBridge = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? new Api33ShaderBridge()
                : null;

        boolean recordBackdrop(@Nullable Activity activity, View tabBar, Rect capsuleBounds) {
            int w = capsuleBounds.width();
            int h = capsuleBounds.height();
            if (w <= 1 || h <= 1) {
                hasBackdrop = false;
                return false;
            }

            ViewGroup contentRoot = findRootContainer(activity, tabBar);
            if (contentRoot == null) {
                hasBackdrop = false;
                return false;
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
                return false;
            }

            tabBar.getLocationInWindow(capWindowLoc);
            int capWinX = capWindowLoc[0] + capsuleBounds.left;
            int capWinY = capWindowLoc[1] + capsuleBounds.top;
            int capWinRight = capWinX + w;
            int capWinBottom = capWinY + h;

            boolean videoSurfaceBehind = false;

            backdropW = w;
            backdropH = h;
            backdropNode.setPosition(0, 0, w, h);
            Canvas rc = backdropNode.beginRecording(w, h);
            try {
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

                        if (!videoSurfaceBehind && containsOverlappingVideoSurface(
                                sibling, capWinX, capWinY, capWinRight, capWinBottom, 0)) {
                            videoSurfaceBehind = true;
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
            return videoSurfaceBehind;
        }

        private boolean containsOverlappingVideoSurface(
                View view,
                int capLeft,
                int capTop,
                int capRight,
                int capBottom,
                int depth
        ) {
            if (depth > 14 || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0.01f) {
                return false;
            }
            if (view instanceof SurfaceView || view instanceof TextureView) {
                view.getLocationInWindow(scanWindowLoc);
                int vl = scanWindowLoc[0];
                int vt = scanWindowLoc[1];
                int vr = vl + view.getWidth();
                int vb = vt + view.getHeight();
                return vr > capLeft && vl < capRight && vb > capTop && vt < capBottom;
            }
            if (view instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) view;
                int count = Math.min(vg.getChildCount(), 16);
                for (int i = 0; i < count; i++) {
                    View child = vg.getChildAt(i);
                    if (child != null && containsOverlappingVideoSurface(
                            child, capLeft, capTop, capRight, capBottom, depth + 1)) {
                        return true;
                    }
                }
            }
            return false;
        }

        boolean drawCapsuleGlass(
                Canvas canvas,
                Rect bounds,
                float radiusPx,
                float frost,
                float rim,
                boolean darkMode,
                @Nullable RectF restingPillRect,
                int restingPillColor
        ) {
            if (!hasBackdrop || backdropW != bounds.width() || backdropH != bounds.height()) {
                return false;
            }
            glassNode.setPosition(0, 0, backdropW, backdropH);
            Canvas gc = glassNode.beginRecording(backdropW, backdropH);
            try {
                gc.drawRenderNode(backdropNode);
                if (restingPillRect != null && !restingPillRect.isEmpty()) {
                    restingPillNodePaint.setColor(restingPillColor);
                    float localLeft = restingPillRect.left - bounds.left;
                    float localTop = restingPillRect.top - bounds.top;
                    float localRight = restingPillRect.right - bounds.left;
                    float localBottom = restingPillRect.bottom - bounds.top;
                    float r = Math.min(restingPillRect.height() * 0.5f, radiusPx);
                    gc.drawRoundRect(localLeft, localTop, localRight, localBottom, r, r, restingPillNodePaint);
                }
            } finally {
                glassNode.endRecording();
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shaderBridge instanceof Api33ShaderBridge) {
                RenderEffect effect = ((Api33ShaderBridge) shaderBridge).createCapsuleEffect(
                        backdropW, backdropH, radiusPx, frost, rim, darkMode
                );
                if (effect != null) {
                    glassNode.setRenderEffect(effect);
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                float blurPx = 4f + 22f * frost;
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
                float slabAlpha,
                float frost,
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
                // Demagnify the capsule glass + resting pill behind the popped 3D switch slab
                float scaleY = 1f - 0.22f * expandP;
                dc.scale(1f, scaleY, dw * 0.5f - offsetX, dh * 0.5f - offsetY);
                dc.drawRenderNode(glassNode);
                dc.restore();
            } finally {
                dropletInputNode.endRecording();
            }

            dropletNode.setPosition(0, 0, dw, dh);
            dropletNode.setAlpha(clamp(slabAlpha, 0f, 1f));
            Canvas out = dropletNode.beginRecording(dw, dh);
            try {
                out.drawRenderNode(dropletInputNode);
            } finally {
                dropletNode.endRecording();
            }

            // Switch glass slab explicitly passes uRim = 0f (no rim brightness)
            RenderEffect effect = ((Api33ShaderBridge) shaderBridge).createDropletEffect(
                    dw, dh, pillRadius, expandP, frost * 0.14f, 0f, darkMode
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
