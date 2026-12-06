/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.navigation;

import android.app.Activity;
import android.app.Application;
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
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;

@SuppressWarnings("unused")
public final class LiquidGlassDock {
    private static final String GRADIENT_VIEW_ID_NAME = "floating_tab_bar_nav_bar_gradient";
    private static final String SHADOW_VIEW_ID_NAME = "tab_bar_shadow";
    private static final String TAB_BAR_ID_NAME = "tab_bar";
    private static final String CONTAINER_MAIN_ID_NAME = "layout_container_main";
    private static final String SWIPE_PAGER_ID_NAME = "swipeable_tab_view_pager";
    private static final String ROOT_CLIPS_LAYOUT_ID_NAME = "root_clips_layout";

    private static final long LITHO_DIMEN_MASK = 0x7ff8000000000000L;
    private static final long LITHO_DIMEN_PX_TAG = 0x7ff9000000000000L;

    private static final WeakHashMap<View, DockController> CONTROLLERS = new WeakHashMap<>();
    private static final AtomicBoolean ACTIVITY_TRACKER_REGISTERED = new AtomicBoolean(false);
    private static volatile WeakReference<View> lastTabBarRef;
    private static volatile WeakReference<Activity> lastDockActivityRef;
    private static volatile WeakReference<Activity> resumedActivityRef;
    private static volatile int lastDockLiftFromBottomPx = 0;
    private static volatile float lastDensity = 3f;

    private static int cachedGradientId = -1;
    private static int cachedShadowId = -1;
    private static int cachedTabBarId = -1;
    private static int cachedContainerMainId = -1;
    private static int cachedSwipePagerId = -1;
    private static int cachedRootClipsLayoutId = -1;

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
        final boolean capsuleShape;
        final int heightPercent;
        final int maxWidthPercent;
        final int buttonSpacingDp;
        final int frostPercent;
        final int rimPercent;

        GlassConfig(
                boolean capsuleShape,
                int heightPercent,
                int maxWidthPercent,
                int buttonSpacingDp,
                int frostPercent,
                int rimPercent
        ) {
            this.capsuleShape = capsuleShape;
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
            int h = capsuleShape ? 1 : 0;
            h = 31 * h + heightPercent;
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
            ensureFullBleedContainers(activity, tabBar);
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
                        ensureFullBleedContainers(unwrapActivity(view.getContext()), view);
                        view.invalidate();
                    }
                });
            }
        }
    }

    public static boolean shouldForceFloatingTabBarStyle() {
        return Pref.liquidGlassDock();
    }

    public static int adjustFloatingContentInset(@Nullable Activity activity, int stockInsetPx) {
        if (!Pref.liquidGlassDock()) {
            return stockInsetPx;
        }
        GlassConfig config = readConfig();
        float density = activity != null
                ? activity.getResources().getDisplayMetrics().density
                : 3f;
        int approxBaseCapH = Math.round(56f * density);
        int scaleDeltaPx = Math.round(approxBaseCapH * ((config.heightPercent - 100) / 100f));
        // Match the 12dp bottom lift in capsule mode + 8dp clearance so Reels seekbar/UI sit above the capsule
        int capsuleExtraPx = config.capsuleShape
                ? Math.round(12f * density) + Math.round(8f * density)
                : 0;
        return Math.max(0, stockInsetPx + scaleDeltaPx + capsuleExtraPx);
    }

    public static long adjustReelsOverlayBottomDimen(long stockDimen) {
        if (!Pref.liquidGlassDock() || !Pref.liquidGlassDockReelsLift()) {
            return stockDimen;
        }
        View tabBar = lastTabBarRef != null ? lastTabBarRef.get() : null;
        if (tabBar == null || (!tabBar.isAttachedToWindow() && tabBar.getParent() == null)) {
            return stockDimen;
        }
        if (tabBar.getVisibility() != View.VISIBLE || tabBar.getAlpha() <= 0.05f) {
            return stockDimen;
        }
        Activity dockActivity = lastDockActivityRef != null ? lastDockActivityRef.get() : null;
        Activity resumed = resumedActivityRef != null ? resumedActivityRef.get() : null;
        if (resumed != null && dockActivity != null && resumed != dockActivity) {
            return stockDimen;
        }
        float density = lastDensity > 0f ? lastDensity : tabBar.getResources().getDisplayMetrics().density;
        int dockTopPx = lastDockLiftFromBottomPx;
        if (dockTopPx <= 0) {
            int barH = tabBar.getHeight();
            if (barH <= 0) {
                ViewGroup.LayoutParams lp = tabBar.getLayoutParams();
                barH = lp != null ? lp.height : 0;
            }
            if (barH <= 0) {
                return stockDimen;
            }
            dockTopPx = barH;
        }
        int gapPx = Math.round(8f * density);
        int existingPadB = resolveRootClipsPaddingBottom(dockActivity);
        int extraPx = Math.max(0, dockTopPx + gapPx - existingPadB);
        if (extraPx == 0) {
            return stockDimen;
        }
        return addPxToLithoDimen(stockDimen, extraPx, density);
    }

    private static long addPxToLithoDimen(long stockDimen, int extraPx, float density) {
        if ((stockDimen & LITHO_DIMEN_MASK) != LITHO_DIMEN_MASK) {
            double baseDp = Double.longBitsToDouble(stockDimen);
            double addedDp = extraPx / (double) Math.max(1f, density);
            return Double.doubleToRawLongBits(baseDp + addedDp);
        }
        if ((stockDimen & LITHO_DIMEN_PX_TAG) == LITHO_DIMEN_PX_TAG) {
            int basePx = (int) (stockDimen & 0xFFFFFFFFL);
            int newPx = Math.max(0, basePx + extraPx);
            return LITHO_DIMEN_PX_TAG | (newPx & 0xFFFFFFFFL);
        }
        return LITHO_DIMEN_PX_TAG | (extraPx & 0xFFFFFFFFL);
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
            hideShadowAndGradient(tabBar);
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
                    return controller.getOrCreateItemTracker(tabItemView);
                }
                int tabBarId = resolveTabBarId();
                if ((tabBarId != 0 && parentView.getId() == tabBarId) || isLiquidGlassBackground(parentView)) {
                    DockController created = getOrCreateController(parentView);
                    return created.getOrCreateItemTracker(tabItemView);
                }
            }
        } catch (Throwable t) {
            Logger.printException(() -> "LiquidGlassDock: filterTabItemBackground failed", t);
        }
        return original;
    }

    static GlassConfig readConfig() {
        return new GlassConfig(
                Pref.liquidGlassDockCapsule(),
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

    private static void hideShadowAndGradient(View tabBar) {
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
        int shadowId = resolveShadowId();
        if (shadowId != 0) {
            View shadowView = parentGroup.findViewById(shadowId);
            if (shadowView != null && shadowView.getVisibility() != View.GONE) {
                shadowView.setVisibility(View.GONE);
            }
        }
    }

    private static void stripExistingTabItemPills(View tabBar, DockController controller) {
        if (!(tabBar instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) tabBar;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null) continue;
            Drawable bg = child.getBackground();
            if (!(bg instanceof TabItemTrackerDrawable)) {
                if (bg == null || bg instanceof StateListDrawable || bg instanceof LayerDrawable) {
                    child.setBackground(controller.getOrCreateItemTracker(child));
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

    private static int resolveContainerMainId() {
        if (cachedContainerMainId == -1) {
            cachedContainerMainId = ResourceUtils.getIdentifier(ResourceType.ID, CONTAINER_MAIN_ID_NAME);
        }
        return cachedContainerMainId;
    }

    private static int resolveSwipePagerId() {
        if (cachedSwipePagerId == -1) {
            cachedSwipePagerId = ResourceUtils.getIdentifier(ResourceType.ID, SWIPE_PAGER_ID_NAME);
        }
        return cachedSwipePagerId;
    }

    private static int resolveRootClipsLayoutId() {
        if (cachedRootClipsLayoutId == -1) {
            cachedRootClipsLayoutId = ResourceUtils.getIdentifier(ResourceType.ID, ROOT_CLIPS_LAYOUT_ID_NAME);
        }
        return cachedRootClipsLayoutId;
    }

    private static int resolveRootClipsPaddingBottom(@Nullable Activity activity) {
        if (activity == null) return 0;
        int rootClipsId = resolveRootClipsLayoutId();
        if (rootClipsId == 0) return 0;
        View rootClips = activity.findViewById(rootClipsId);
        if (rootClips == null || !rootClips.isShown() || rootClips.getWidth() <= 0) {
            return 0;
        }
        Rect rect = new Rect();
        if (!rootClips.getGlobalVisibleRect(rect) || rect.height() <= 0) {
            return 0;
        }
        return Math.max(0, rootClips.getPaddingBottom());
    }

    private static void ensureActivityTracker(@Nullable Context context) {
        if (context == null || ACTIVITY_TRACKER_REGISTERED.get()) return;
        Context appContext = context.getApplicationContext();
        if (!(appContext instanceof Application)) return;
        if (!ACTIVITY_TRACKER_REGISTERED.compareAndSet(false, true)) return;
        ((Application) appContext).registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {}

            @Override
            public void onActivityStarted(@NonNull Activity activity) {}

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
                resumedActivityRef = new WeakReference<>(activity);
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {}

            @Override
            public void onActivityStopped(@NonNull Activity activity) {}

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {}

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {}
        });
    }

    private static void updateReelsDockMetrics(
            @Nullable View tabBar,
            @Nullable Activity activity,
            int dockLiftFromBottomPx,
            float density
    ) {
        if (tabBar != null) {
            lastTabBarRef = new WeakReference<>(tabBar);
        }
        if (activity != null) {
            lastDockActivityRef = new WeakReference<>(activity);
        }
        if (dockLiftFromBottomPx > 0) {
            lastDockLiftFromBottomPx = dockLiftFromBottomPx;
        }
        if (density > 0f) {
            lastDensity = density;
        }
    }

    private static void ensureFullBleedContainers(@Nullable Activity activity, View tabBar) {
        if (tabBar.isClickable()) {
            tabBar.setClickable(false);
        }
        if (activity == null) return;
        if (activity.getResources().getConfiguration().screenWidthDp >= 600) {
            return;
        }
        clearBottomMargin(activity.findViewById(resolveContainerMainId()));
        clearBottomMargin(activity.findViewById(resolveSwipePagerId()));
        int shadowId = resolveShadowId();
        if (shadowId != 0) {
            View shadow = activity.findViewById(shadowId);
            if (shadow != null && shadow.getVisibility() != View.GONE) {
                shadow.setVisibility(View.GONE);
            }
        }
    }

    private static void clearBottomMargin(@Nullable View view) {
        if (view == null) return;
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
            if (mlp.bottomMargin != 0) {
                mlp.bottomMargin = 0;
                view.setLayoutParams(mlp);
            }
        }
    }

    private static boolean isNightMode(Context context) {
        int mask = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }

    @SuppressWarnings("deprecation")
    private static int resolveBottomSystemInset(View tabBar, int fallbackPadB) {
        WindowInsets insets = tabBar.getRootWindowInsets();
        if (insets != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                int navBottom = Api30InsetsBridge.getNavBarBottom(insets);
                if (navBottom > 0) return navBottom;
            }
            int sysBottom = insets.getSystemWindowInsetBottom();
            if (sysBottom > 0) return sysBottom;
        }
        return Math.max(0, fallbackPadB);
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static final class Api30InsetsBridge {
        static int getNavBarBottom(WindowInsets insets) {
            return insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom;
        }
    }

    /**
     * Zero-draw stateful tracker assigned to each tab child so press-down and selection
     * transitions immediately wake up the spring animator without conflicting with click/long-press.
     */
    private static final class TabItemTrackerDrawable extends Drawable {
        private final WeakReference<DockController> controllerRef;
        private final WeakReference<View> itemViewRef;
        private boolean wasPressed;
        private boolean wasSelected;

        TabItemTrackerDrawable(DockController controller, View itemView) {
            this.controllerRef = new WeakReference<>(controller);
            this.itemViewRef = new WeakReference<>(itemView);
            this.wasPressed = itemView.isPressed();
            this.wasSelected = itemView.isSelected();
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(@NonNull int[] state) {
            boolean pressed = false;
            boolean selected = false;
            for (int attr : state) {
                if (attr == android.R.attr.state_pressed) pressed = true;
                else if (attr == android.R.attr.state_selected) selected = true;
            }
            DockController controller = controllerRef.get();
            View itemView = itemViewRef.get();
            if (controller != null && itemView != null) {
                if (pressed && !wasPressed) {
                    controller.onTabPressed();
                }
                if (selected && !wasSelected) {
                    controller.onTabSelected(itemView);
                }
            }
            wasPressed = pressed;
            wasSelected = selected;
            return false;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSPARENT;
        }
    }

    private static final class DockController implements
            ViewTreeObserver.OnPreDrawListener,
            View.OnAttachStateChangeListener,
            Choreographer.FrameCallback {

        private final float density;
        private final LiquidGlassCapsuleDrawable drawable;
        private final DropletOverlayDrawable overlayDrawable;

        private WeakReference<Activity> activityRef = new WeakReference<>(null);
        private WeakReference<View> tabBarRef = new WeakReference<>(null);
        private WeakReference<ViewGroup> overlayHostRef = new WeakReference<>(null);
        private ViewTreeObserver observedTree;
        private boolean attached;
        private boolean animScheduled;
        private boolean isRecording;

        private boolean hasBaseline;
        private boolean hasFloatingInsets;
        private final Rect floatingInsets = new Rect();
        private int baseBottomSystemInset;
        private int basePadL;
        private int basePadT;
        private int basePadR;
        private int basePadB;
        private int baseCapH;
        private int lastAppliedConfigSig = Integer.MIN_VALUE;
        private int lastAppliedParentWidth = -1;
        private int lastSpacingChildCount = -1;
        private int lastAppliedBarHeight = -1;
        private int lastAppliedPadBottom = -1;

        private final List<View> visibleChildren = new ArrayList<>(6);
        private int selectedIndex = 0;
        private float animatedIndex = 0f;
        private float indexVelocity = 0f;
        private float smoothVelocity = 0f;

        private float popProgress = 0f;
        private float popVelocity = 0f;
        private float expandProgress = 0f;
        private float expandVelocity = 0f;

        private long pressLatchUntilMs = 0L;
        private long lastFrameNanos = 0L;
        private boolean initialized = false;

        DockController(Context context) {
            this.density = context.getResources().getDisplayMetrics().density;
            this.drawable = new LiquidGlassCapsuleDrawable(context, isNightMode(context));
            this.overlayDrawable = new DropletOverlayDrawable(this);
        }

        Drawable getOrCreateItemTracker(View itemView) {
            Drawable existing = itemView.getBackground();
            if (existing instanceof TabItemTrackerDrawable) {
                return existing;
            }
            return new TabItemTrackerDrawable(this, itemView);
        }

        void captureBaselineIfNeeded(View tabBar) {
            Drawable bg = tabBar.getBackground();
            boolean cameFromFloating = bg instanceof InsetDrawable;
            if (hasBaseline && (isLiquidGlassBackground(tabBar) || (hasFloatingInsets && !cameFromFloating))) {
                return;
            }
            Rect ext = extractInsets(bg);

            basePadL = tabBar.getPaddingLeft();
            basePadT = tabBar.getPaddingTop();
            basePadR = tabBar.getPaddingRight();
            basePadB = tabBar.getPaddingBottom();

            ViewGroup.LayoutParams lp = tabBar.getLayoutParams();
            int origHeight = lp != null && lp.height > 0 ? lp.height : tabBar.getHeight();

            if (cameFromFloating) {
                floatingInsets.set(ext);
                hasFloatingInsets = true;
                baseBottomSystemInset = ext.bottom;
                if (origHeight <= 0) {
                    origHeight = Math.round(60f * density) + ext.top + ext.bottom;
                }
                baseCapH = Math.max(Math.round(40f * density), origHeight - ext.top - ext.bottom);
            } else {
                baseBottomSystemInset = resolveBottomSystemInset(tabBar, Math.max(0, basePadB - Math.round(6f * density)));
                if (!hasFloatingInsets) {
                    int defaultMarginX = Math.round(16f * density);
                    int defaultTop = Math.round(8f * density);
                    floatingInsets.set(defaultMarginX, defaultTop, defaultMarginX, baseBottomSystemInset);
                }
                if (origHeight <= 0) {
                    origHeight = Math.round(60f * density) + baseBottomSystemInset;
                }
                baseCapH = Math.max(Math.round(40f * density), origHeight - baseBottomSystemInset);
            }

            hasBaseline = true;
            lastAppliedConfigSig = Integer.MIN_VALUE;
        }

        void attach(@Nullable Activity activity, View tabBar) {
            ensureActivityTracker(tabBar.getContext());
            if (activity != null) {
                activityRef = new WeakReference<>(activity);
                lastDockActivityRef = new WeakReference<>(activity);
            }
            lastTabBarRef = new WeakReference<>(tabBar);
            lastDensity = density;
            disableClippingForPop(tabBar);
            attachOverlayHost(tabBar);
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

        private void attachOverlayHost(View tabBar) {
            ViewGroup newHost = findOverlayHost(tabBar);
            ViewGroup oldHost = overlayHostRef.get();
            if (oldHost != newHost) {
                if (oldHost != null) {
                    oldHost.getOverlay().remove(overlayDrawable);
                }
                overlayHostRef = new WeakReference<>(newHost);
                if (newHost != null) {
                    syncOverlayBounds(newHost);
                    newHost.getOverlay().add(overlayDrawable);
                }
            } else if (newHost != null) {
                syncOverlayBounds(newHost);
            }
        }

        @Nullable
        private ViewGroup findOverlayHost(View tabBar) {
            int minExtra = Math.round(32f * density);
            int barH = tabBar.getHeight();
            ViewParent cursor = tabBar.getParent();
            ViewGroup firstGroup = cursor instanceof ViewGroup ? (ViewGroup) cursor : null;
            while (cursor instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) cursor;
                if (vg.getHeight() == 0 || barH == 0 || vg.getHeight() >= barH + minExtra) {
                    return vg;
                }
                if (vg.getId() == android.R.id.content) {
                    return vg;
                }
                cursor = vg.getParent();
            }
            return firstGroup;
        }

        private void syncOverlayBounds(ViewGroup host) {
            int w = host.getWidth();
            int h = host.getHeight();
            if (w > 0 && h > 0) {
                overlayDrawable.setBounds(0, 0, w, h);
            }
        }

        private static void disableClippingForPop(View tabBar) {
            tabBar.setElevation(0f);
            tabBar.setClipToOutline(false);
            tabBar.setOutlineProvider(null);
            if (tabBar instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) tabBar;
                group.setClipChildren(false);
                group.setClipToPadding(false);
            }
            ViewParent cursor = tabBar.getParent();
            for (int depth = 0; depth < 3 && cursor instanceof ViewGroup; depth++) {
                ViewGroup vg = (ViewGroup) cursor;
                vg.setClipChildren(false);
                vg.setClipToPadding(false);
                vg.setClipToOutline(false);
                cursor = vg.getParent();
            }
        }

        void applyConfigAndLayout(View tabBar, GlassConfig config) {
            if (!hasBaseline) {
                captureBaselineIfNeeded(tabBar);
            }
            disableClippingForPop(tabBar);
            attachOverlayHost(tabBar);
            hideShadowAndGradient(tabBar);
            drawable.setConfig(config);

            int parentWidth = resolveContainerWidth(tabBar);
            int childCount = tabBar instanceof ViewGroup ? ((ViewGroup) tabBar).getChildCount() : 0;
            int sig = config.signature();
            ViewGroup.LayoutParams currentLp = tabBar.getLayoutParams();
            int currentBarH = currentLp != null ? currentLp.height : -1;
            if (isLiquidGlassBackground(tabBar)
                    && sig == lastAppliedConfigSig
                    && parentWidth == lastAppliedParentWidth
                    && childCount == lastSpacingChildCount
                    && currentBarH == lastAppliedBarHeight
                    && tabBar.getPaddingBottom() == lastAppliedPadBottom) {
                return;
            }
            lastAppliedConfigSig = sig;
            lastAppliedParentWidth = parentWidth;
            lastSpacingChildCount = childCount;

            int scaledCapH = Math.max(
                    Math.round(40f * density),
                    Math.round(baseCapH * (config.heightPercent / 100f))
            );
            int deltaH = scaledCapH - baseCapH;
            int baseDockPadB = Math.max(baseBottomSystemInset, basePadB + Math.round(deltaH * 0.5f));

            int spacingDeltaDp = config.buttonSpacingDp - 5;
            int tightenPadX = spacingDeltaDp < 0
                    ? Math.round((-spacingDeltaDp) * density * 1.4f)
                    : 0;
            int halfGapPx = spacingDeltaDp > 0
                    ? Math.round(spacingDeltaDp * 0.5f * density)
                    : 0;

            int targetCapW;
            int newBarH;
            int newPadL;
            int newPadR;
            int newPadB;

            if (config.capsuleShape) {
                int floatLiftPx = Math.round(12f * density);
                int capsuleBottomInset = floatingInsets.bottom + floatLiftPx;
                int baseCapW = Math.max(1, parentWidth - floatingInsets.left - floatingInsets.right);
                targetCapW = Math.round(baseCapW * (config.maxWidthPercent / 100f));
                int extraMarginX = Math.max(0, (baseCapW - targetCapW) / 2);
                newBarH = scaledCapH + floatingInsets.top + capsuleBottomInset;

                InsetDrawable wrapped = new InsetDrawable(
                        drawable,
                        floatingInsets.left + extraMarginX,
                        floatingInsets.top,
                        floatingInsets.right + extraMarginX,
                        capsuleBottomInset
                );
                tabBar.setBackground(wrapped);
                newPadL = basePadL + extraMarginX + tightenPadX;
                newPadR = basePadR + extraMarginX + tightenPadX;
                newPadB = baseDockPadB + floatLiftPx;
            } else {
                targetCapW = parentWidth;
                newBarH = scaledCapH + baseBottomSystemInset;
                tabBar.setBackground(drawable);
                newPadL = basePadL + tightenPadX;
                newPadR = basePadR + tightenPadX;
                newPadB = baseDockPadB;
            }

            // setBackground resets View padding to the Drawable's padding, so restore Instagram's
            // icon centering padding immediately afterward.
            tabBar.setPadding(newPadL, basePadT, newPadR, newPadB);
            drawable.setContentAreaMetrics(scaledCapH, baseBottomSystemInset);

            ViewGroup.LayoutParams lp = tabBar.getLayoutParams();
            if (lp != null && lp.height != newBarH) {
                lp.height = newBarH;
                tabBar.setLayoutParams(lp);
            }
            lastAppliedBarHeight = newBarH;
            lastAppliedPadBottom = newPadB;
            int dockLiftFromBottomPx = config.capsuleShape
                    ? scaledCapH + floatingInsets.bottom + Math.round(12f * density)
                    : newBarH;
            updateReelsDockMetrics(tabBar, activityRef.get(), dockLiftFromBottomPx, density);

            if (tabBar instanceof ViewGroup) {
                applyChildSpacing((ViewGroup) tabBar, halfGapPx, targetCapW);
                stripExistingTabItemPills(tabBar, this);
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

        void onTabPressed() {
            pressLatchUntilMs = Math.max(pressLatchUntilMs, SystemClock.uptimeMillis() + 180L);
            scheduleAnim();
            invalidateVisuals();
        }

        void onTabSelected(View selectedChild) {
            View tabBar = tabBarRef.get();
            if (tabBar instanceof ViewGroup) {
                collectVisibleChildren((ViewGroup) tabBar);
                int idx = visibleChildren.indexOf(selectedChild);
                if (idx < 0) idx = findSelectedVisibleIndex();
                if (idx >= 0) {
                    selectedIndex = idx;
                    if (!initialized) {
                        animatedIndex = idx;
                        initialized = true;
                    } else {
                        pressLatchUntilMs = Math.max(pressLatchUntilMs, SystemClock.uptimeMillis() + 180L);
                    }
                    updateSlotGeometry();
                }
            }
            scheduleAnim();
            invalidateVisuals();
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

        private void invalidateVisuals() {
            drawable.invalidateSelf();
            View tabBar = tabBarRef.get();
            if (tabBar != null) {
                tabBar.invalidate();
            }
            overlayDrawable.invalidateSelf();
            ViewGroup host = overlayHostRef.get();
            if (host != null) {
                host.invalidate();
            }
        }

        @Override
        public void onViewAttachedToWindow(@NonNull View v) {
            attached = true;
            disableClippingForPop(v);
            attachOverlayHost(v);
            registerPreDraw(v);
            scheduleAnim();
        }

        @Override
        public void onViewDetachedFromWindow(@NonNull View v) {
            attached = false;
            detachPreDraw();
            cancelAnim();
            ViewGroup oldHost = overlayHostRef.get();
            if (oldHost != null) {
                oldHost.getOverlay().remove(overlayDrawable);
            }
        }

        @Override
        public boolean onPreDraw() {
            View tabBar = tabBarRef.get();
            if (tabBar == null || isRecording) return true;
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
                        pressLatchUntilMs = Math.max(pressLatchUntilMs, SystemClock.uptimeMillis() + 180L);
                    }
                    scheduleAnim();
                } else if (anyChildPressed()) {
                    pressLatchUntilMs = Math.max(pressLatchUntilMs, SystemClock.uptimeMillis() + 180L);
                    scheduleAnim();
                }
                updateSlotGeometry();
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                isRecording = true;
                try {
                    drawable.prepareFrameNodes(activityRef.get(), tabBar, popProgress);
                } finally {
                    isRecording = false;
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

            boolean settled = Math.abs(targetIdx - animatedIndex) < 0.002f
                    && Math.abs(indexVelocity) < 0.01f
                    && Math.abs(targetPop - popProgress) < 0.003f
                    && Math.abs(popVelocity) < 0.01f
                    && Math.abs(targetPop - expandProgress) < 0.003f
                    && Math.abs(expandVelocity) < 0.01f;
            if (settled) {
                animatedIndex = targetIdx;
                indexVelocity = 0f;
                smoothVelocity = 0f;
                popProgress = targetPop;
                popVelocity = 0f;
                expandProgress = targetPop;
                expandVelocity = 0f;
                lastFrameNanos = 0L;
            } else {
                scheduleAnim();
            }

            updateSlotGeometry();
            invalidateVisuals();
        }

        void drawOverlayDroplet(@NonNull Canvas canvas) {
            if (popProgress <= 0.015f) return;
            View tabBar = tabBarRef.get();
            ViewGroup host = overlayHostRef.get();
            if (tabBar == null || host == null || tabBar.getVisibility() != View.VISIBLE || tabBar.getAlpha() <= 0.01f) {
                return;
            }
            float dx = 0f;
            float dy = 0f;
            View cursor = tabBar;
            while (cursor != null && cursor != host) {
                dx += cursor.getLeft() + cursor.getTranslationX();
                dy += cursor.getTop() + cursor.getTranslationY();
                ViewParent p = cursor.getParent();
                if (p instanceof ViewGroup) {
                    dx -= ((ViewGroup) p).getScrollX();
                    dy -= ((ViewGroup) p).getScrollY();
                    cursor = (ViewGroup) p;
                } else {
                    cursor = null;
                }
            }
            int save = canvas.save();
            canvas.translate(dx, dy);
            drawable.drawSelectionDroplet(canvas);
            canvas.restoreToCount(save);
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
                drawable.setSelectionState(false, 0f, -1f, 0f, 0f, 0f, 0f, 0f);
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
            float centerY = lerp(
                    leftChild.getTop() + leftChild.getHeight() * 0.5f,
                    rightChild.getTop() + rightChild.getHeight() * 0.5f,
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
                    centerY > 1f ? centerY : -1f,
                    slotWidth,
                    popProgress,
                    expandProgress,
                    jelly[0],
                    jelly[1]
            );
        }

        private static float lerp(float a, float b, float t) {
            return a + (b - a) * t;
        }
    }

    private static final class DropletOverlayDrawable extends Drawable {
        private final DockController controller;

        DropletOverlayDrawable(DockController controller) {
            this.controller = controller;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            controller.drawOverlayDroplet(canvas);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    static final class LiquidGlassCapsuleDrawable extends Drawable {
        private final float density;
        private boolean darkMode;
        private GlassConfig config = new GlassConfig(true, 100, 100, 20, 20, 0);

        private int contentAreaHeightPx;
        private int bottomSystemInsetPx;

        private boolean hasSelection;
        private float selectionCenterX;
        private float selectionCenterY = -1f;
        private float selectionSlotWidth;
        private float popProgress;
        private float expandProgress;
        private float jellyWidthDelta;
        private float jellyHeightDelta;

        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bodyFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pillFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final RectF dockRect = new RectF();
        private final RectF restingPillRect = new RectF();
        private final RectF dropletRect = new RectF();
        private final Path dockPath = new Path();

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
                    ? new Api29RenderBridge(density)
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

        void setContentAreaMetrics(int contentHeightPx, int bottomInsetPx) {
            this.contentAreaHeightPx = Math.max(Math.round(36f * density), contentHeightPx);
            this.bottomSystemInsetPx = Math.max(0, bottomInsetPx);
        }

        void setSelectionState(
                boolean hasSelection,
                float centerX,
                float centerY,
                float slotWidth,
                float popProgress,
                float expandProgress,
                float jellyWidthDelta,
                float jellyHeightDelta
        ) {
            this.hasSelection = hasSelection;
            this.selectionCenterX = centerX;
            this.selectionCenterY = centerY;
            this.selectionSlotWidth = slotWidth;
            this.popProgress = popProgress;
            this.expandProgress = expandProgress;
            this.jellyWidthDelta = jellyWidthDelta;
            this.jellyHeightDelta = jellyHeightDelta;
        }

        @RequiresApi(Build.VERSION_CODES.Q)
        void prepareFrameNodes(@Nullable Activity activity, View tabBar, float pop) {
            if (!(renderBridge instanceof Api29RenderBridge)) return;
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;

            Api29RenderBridge bridge = (Api29RenderBridge) renderBridge;
            if (!bridge.recordBackdrop(activity, tabBar, bounds)) return;

            boolean capsule = config.capsuleShape;
            float radius = capsule ? bounds.height() * 0.5f : 0f;
            bridge.recordDockGlass(bounds, radius, config.frost(), config.rim(), darkMode);

            if (pop > 0.015f) {
                computeRestingPillRect(bounds);
                ensureDynamicGradients(bounds);
                int washColor = computeWashColor();
                bridge.recordUnderlay(
                        tabBar,
                        bounds,
                        radius,
                        capsule,
                        washColor,
                        hasSelection && selectionSlotWidth > 1f ? restingPillRect : null,
                        pillFillPaint.getColor(),
                        config.rim() > 0.005f ? rimStrokePaint : null
                );
            }
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;

            boolean capsule = config.capsuleShape;
            float radius = capsule ? bounds.height() * 0.5f : 0f;
            float capsuleScale = capsule
                    ? (1f + 0.03f * clamp(expandProgress, 0f, 1.15f))
                    : 1f;
            float cx = bounds.exactCenterX();
            float cy = bounds.exactCenterY();

            dockRect.set(bounds);
            dockPath.reset();
            if (radius > 0.5f) {
                dockPath.addRoundRect(dockRect, radius, radius, Path.Direction.CW);
            } else {
                dockPath.addRect(dockRect, Path.Direction.CW);
            }

            ensureDynamicGradients(bounds);

            int popSave = canvas.save();
            if (Math.abs(capsuleScale - 1f) > 0.0005f) {
                canvas.scale(capsuleScale, capsuleScale, cx, cy);
            }

            // 1. Soft ambient shadow behind floating capsule only
            if (capsule) {
                shadowPaint.setShadowLayer(10f * density, 0f, 3f * density,
                        darkMode ? 0x55000000 : 0x22000000);
                canvas.drawRoundRect(dockRect, radius, radius, shadowPaint);
            }

            // 2. Refracted / blurred dock backdrop ONLY (never blur the resting pill inside the shader!)
            boolean drewHardwareGlass = false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    && canvas.isHardwareAccelerated()
                    && renderBridge instanceof Api29RenderBridge) {
                drewHardwareGlass = ((Api29RenderBridge) renderBridge).drawDockGlass(canvas, bounds);
            }

            int clipSave = canvas.save();
            canvas.clipPath(dockPath);
            if (!drewHardwareGlass) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    bodyFillPaint.setShader(null);
                    int alpha = Math.round((0.52f + 0.34f * config.frost()) * 215f);
                    bodyFillPaint.setColor(darkMode
                            ? Color.argb(alpha, 18, 21, 26)
                            : Color.argb(alpha, 244, 247, 251));
                }
                canvas.drawRect(dockRect, bodyFillPaint);
            } else {
                // Consistent translucent dark/light glass wash across ALL tabs (including Reels)
                bodyFillPaint.setShader(null);
                bodyFillPaint.setColor(computeWashColor());
                canvas.drawRect(dockRect, bodyFillPaint);
            }

            // 3. Crisp resting selection pill drawn ON TOP of the blurred dock glass
            if (hasSelection && selectionSlotWidth > 1f) {
                computeRestingPillRect(bounds);
                float restRadius = Math.min(restingPillRect.height() * 0.5f,
                        radius > 0.5f ? radius : restingPillRect.height() * 0.5f);
                canvas.drawRoundRect(restingPillRect, restRadius, restRadius, pillFillPaint);
            }
            canvas.restoreToCount(clipSave);

            // 4. Specular outer rim ONLY when rimBrightness > 0 (default is 0)
            if (config.rim() > 0.005f) {
                if (capsule) {
                    canvas.drawRoundRect(dockRect, radius, radius, rimStrokePaint);
                } else {
                    float y = dockRect.top + rimStrokePaint.getStrokeWidth() * 0.5f;
                    canvas.drawLine(dockRect.left, y, dockRect.right, y, rimStrokePaint);
                }
            }

            canvas.restoreToCount(popSave);
        }

        void drawSelectionDroplet(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty() || !hasSelection || selectionSlotWidth <= 1f) return;
            float pop = clamp(popProgress, 0f, 1.5f);
            if (pop <= 0.015f) return;

            float areaH = resolveContentAreaHeight(bounds);
            float dropletW = selectionSlotWidth * (0.96f + Math.min(jellyWidthDelta, 0.12f) + 0.04f * pop);
            float dropletH = areaH * (0.94f + 0.30f * pop) * Math.max(0.95f, 1f + jellyHeightDelta * 0.25f);
            float dropletCornerDp = clamp((dropletH / density) * 0.38f, 22f, 28f);
            float dropletRadius = dropletCornerDp * density;

            float minCenter = bounds.left + dropletW * 0.5f + 2f * density;
            float maxCenter = bounds.right - dropletW * 0.5f - 2f * density;
            float cx = minCenter <= maxCenter
                    ? clamp(selectionCenterX, minCenter, maxCenter)
                    : bounds.exactCenterX();
            float cy = resolveIconCenterY(bounds, areaH);

            dropletRect.set(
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
                        dropletRect,
                        dropletRadius,
                        pop,
                        slabAlpha,
                        config.frost(),
                        darkMode
                );
            }
            if (!drewDroplet) {
                int fillAlpha = Math.round(slabAlpha * (darkMode ? 48f : 60f));
                pillFillPaint.setColor(Color.argb(fillAlpha, 255, 255, 255));
                canvas.drawRoundRect(dropletRect, dropletRadius, dropletRadius, pillFillPaint);
                updateRestingPillColor();
            }
        }

        private float resolveContentAreaHeight(Rect bounds) {
            if (config.capsuleShape) {
                return Math.max(36f * density, bounds.height());
            }
            if (contentAreaHeightPx > 0) {
                return Math.min(bounds.height(), contentAreaHeightPx);
            }
            return Math.max(36f * density, bounds.height() - bottomSystemInsetPx);
        }

        private float resolveIconCenterY(Rect bounds, float areaH) {
            if (selectionCenterY > 1f) {
                return selectionCenterY;
            }
            return bounds.top + areaH * 0.5f;
        }

        private void computeRestingPillRect(Rect bounds) {
            float areaH = resolveContentAreaHeight(bounds);
            float padY = 4f * density;
            float w = Math.max(selectionSlotWidth - 6f * density, 28f * density);
            float h = Math.max(areaH - padY * 2f, 20f * density);
            float minCenter = bounds.left + w * 0.5f + 2f * density;
            float maxCenter = bounds.right - w * 0.5f - 2f * density;
            float cx = minCenter <= maxCenter
                    ? clamp(selectionCenterX, minCenter, maxCenter)
                    : bounds.exactCenterX();
            float cy = resolveIconCenterY(bounds, areaH);
            restingPillRect.set(cx - w * 0.5f, cy - h * 0.5f, cx + w * 0.5f, cy + h * 0.5f);
        }

        private int computeWashColor() {
            float frost = config.frost();
            float wash = darkMode ? (0.06f + 0.16f * frost) : (0.08f + 0.18f * frost);
            int washAlpha = Math.round(clamp(wash, 0f, 0.85f) * 255f);
            return darkMode
                    ? Color.argb(washAlpha, 16, 19, 24)
                    : Color.argb(washAlpha, 244, 247, 252);
        }

        private void updateStaticPaints() {
            shadowPaint.setColor(Color.TRANSPARENT);
            rimStrokePaint.setStrokeWidth(1f * density);
            updateRestingPillColor();
        }

        private void updateRestingPillColor() {
            pillFillPaint.setColor(darkMode ? 0x22FFFFFF : 0x160F172A);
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

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                float frost = config.frost();
                int fillTop = darkMode
                        ? Color.argb(Math.round((0.55f + 0.30f * frost) * 200f), 22, 25, 30)
                        : Color.argb(Math.round((0.55f + 0.30f * frost) * 215f), 248, 250, 252);
                int fillBot = darkMode
                        ? Color.argb(Math.round((0.68f + 0.25f * frost) * 210f), 12, 14, 18)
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
                float r = config.capsuleShape ? bounds.height() * 0.5f : 0f;
                outline.setRoundRect(bounds, r);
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
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static final class Api29RenderBridge {
        private final float density;
        private final RenderNode backdropNode = new RenderNode("PikoLiquidGlassBackdrop");
        private final RenderNode glassNode = new RenderNode("PikoLiquidGlassDock");
        private final RenderNode underlayNode = new RenderNode("PikoLiquidGlassUnderlay");
        private final RenderNode dropletInputNode = new RenderNode("PikoLiquidGlassDropletIn");
        private final RenderNode dropletNode = new RenderNode("PikoLiquidGlassDroplet");

        private final int[] tabBarWindowLoc = new int[2];
        private final int[] parentWindowLoc = new int[2];
        private final List<View> ancestorChain = new ArrayList<>(12);
        private final Matrix matrixCache = new Matrix();
        private final Paint underlayWashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint underlayPillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path underlayClipPath = new Path();

        private boolean hasBackdrop;
        private boolean hasGlass;
        private boolean hasUnderlay;
        private int backdropOriginX;
        private int backdropOriginY;
        private int backdropW;
        private int backdropH;
        private int dockW;
        private int dockH;

        @Nullable
        private final Object shaderBridge = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? new Api33ShaderBridge()
                : null;

        Api29RenderBridge(float density) {
            this.density = density;
        }

        boolean recordBackdrop(@Nullable Activity activity, View tabBar, Rect dockBounds) {
            int dw = dockBounds.width();
            int dh = dockBounds.height();
            if (dw <= 1 || dh <= 1) {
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

            int padX = Math.round(8f * density);
            int padTop = Math.round(24f * density);
            int padBot = Math.round(12f * density);

            backdropOriginX = dockBounds.left - padX;
            backdropOriginY = dockBounds.top - padTop;
            backdropW = dw + padX * 2;
            backdropH = dh + padTop + padBot;
            dockW = dw;
            dockH = dh;

            tabBar.getLocationInWindow(tabBarWindowLoc);
            int capWinX = tabBarWindowLoc[0] + backdropOriginX;
            int capWinY = tabBarWindowLoc[1] + backdropOriginY;

            backdropNode.setPosition(0, 0, backdropW, backdropH);
            Canvas rc = backdropNode.beginRecording(backdropW, backdropH);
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
            return hasBackdrop;
        }

        void recordDockGlass(
                Rect dockBounds,
                float radiusPx,
                float frost,
                float rim,
                boolean darkMode
        ) {
            if (!hasBackdrop) {
                hasGlass = false;
                return;
            }
            int w = dockBounds.width();
            int h = dockBounds.height();
            glassNode.setPosition(0, 0, w, h);
            Canvas gc = glassNode.beginRecording(w, h);
            try {
                gc.translate(backdropOriginX - dockBounds.left, backdropOriginY - dockBounds.top);
                gc.drawRenderNode(backdropNode);
            } finally {
                glassNode.endRecording();
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shaderBridge instanceof Api33ShaderBridge) {
                RenderEffect effect = ((Api33ShaderBridge) shaderBridge).createCapsuleEffect(
                        w, h, radiusPx, frost, rim, darkMode
                );
                if (effect != null) {
                    glassNode.setRenderEffect(effect);
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                float blurPx = 4f + 22f * frost;
                glassNode.setRenderEffect(Api31BlurBridge.createBlur(blurPx));
            }
            hasGlass = true;
        }

        void recordUnderlay(
                View tabBar,
                Rect dockBounds,
                float radiusPx,
                boolean capsule,
                int washColor,
                @Nullable RectF restingPillRect,
                int restingPillColor,
                @Nullable Paint rimPaint
        ) {
            if (!hasGlass) {
                hasUnderlay = false;
                return;
            }
            underlayNode.setPosition(0, 0, backdropW, backdropH);
            Canvas uc = underlayNode.beginRecording(backdropW, backdropH);
            try {
                float dockOffX = dockBounds.left - backdropOriginX;
                float dockOffY = dockBounds.top - backdropOriginY;

                int dockSave = uc.save();
                uc.translate(dockOffX, dockOffY);
                uc.drawRenderNode(glassNode);

                underlayClipPath.reset();
                if (radiusPx > 0.5f) {
                    underlayClipPath.addRoundRect(0f, 0f, dockW, dockH, radiusPx, radiusPx, Path.Direction.CW);
                } else {
                    underlayClipPath.addRect(0f, 0f, dockW, dockH, Path.Direction.CW);
                }
                int clipSave = uc.save();
                uc.clipPath(underlayClipPath);
                underlayWashPaint.setColor(washColor);
                uc.drawRect(0f, 0f, dockW, dockH, underlayWashPaint);

                if (restingPillRect != null && !restingPillRect.isEmpty()) {
                    underlayPillPaint.setColor(restingPillColor);
                    float pl = restingPillRect.left - dockBounds.left;
                    float pt = restingPillRect.top - dockBounds.top;
                    float pr = restingPillRect.right - dockBounds.left;
                    float pb = restingPillRect.bottom - dockBounds.top;
                    float r = restingPillRect.height() * 0.5f;
                    uc.drawRoundRect(pl, pt, pr, pb, r, r, underlayPillPaint);
                }
                uc.restoreToCount(clipSave);

                if (rimPaint != null) {
                    if (capsule) {
                        uc.drawRoundRect(0f, 0f, dockW, dockH, radiusPx, radiusPx, rimPaint);
                    } else {
                        float y = rimPaint.getStrokeWidth() * 0.5f;
                        uc.drawLine(0f, y, dockW, y, rimPaint);
                    }
                }
                uc.restoreToCount(dockSave);

                // Record visible tab icons/children into underlayNode so the foreground droplet
                // bends and magnifies them as it slides across the dock.
                if (tabBar instanceof ViewGroup) {
                    ViewGroup group = (ViewGroup) tabBar;
                    int count = group.getChildCount();
                    for (int i = 0; i < count; i++) {
                        View child = group.getChildAt(i);
                        if (child == null || child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0.01f) {
                            continue;
                        }
                        int childSave = uc.save();
                        uc.translate(child.getLeft() - backdropOriginX, child.getTop() - backdropOriginY);
                        Matrix m = child.getMatrix();
                        if (!m.isIdentity()) {
                            matrixCache.set(m);
                            uc.concat(matrixCache);
                        }
                        child.draw(uc);
                        uc.restoreToCount(childSave);
                    }
                }
                hasUnderlay = true;
            } catch (Throwable ignored) {
                hasUnderlay = false;
            } finally {
                underlayNode.endRecording();
            }
        }

        boolean drawDockGlass(Canvas canvas, Rect bounds) {
            if (!hasGlass || dockW != bounds.width() || dockH != bounds.height()) {
                return false;
            }
            int save = canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.drawRenderNode(glassNode);
            canvas.restoreToCount(save);
            return true;
        }

        boolean drawDropletGlass(
                Canvas canvas,
                RectF pillRect,
                float pillRadius,
                float popProgress,
                float slabAlpha,
                float frost,
                boolean darkMode
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                    || !(shaderBridge instanceof Api33ShaderBridge)
                    || !hasBackdrop
                    || !hasUnderlay) {
                return false;
            }
            int dw = Math.max(2, Math.round(pillRect.width()));
            int dh = Math.max(2, Math.round(pillRect.height()));
            float expandP = clamp(0.35f + 0.65f * popProgress, 0f, 1f);
            float offsetX = backdropOriginX - pillRect.left;
            float offsetY = backdropOriginY - pillRect.top;

            dropletInputNode.setPosition(0, 0, dw, dh);
            Canvas dc = dropletInputNode.beginRecording(dw, dh);
            try {
                dc.save();
                dc.translate(offsetX, offsetY);
                dc.drawRenderNode(backdropNode);
                // Demagnify the dock glass + resting pill + icons behind the popped 3D switch slab
                float scaleY = 1f - 0.22f * expandP;
                dc.scale(1f, scaleY, dw * 0.5f - offsetX, dh * 0.5f - offsetY);
                dc.drawRenderNode(underlayNode);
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
