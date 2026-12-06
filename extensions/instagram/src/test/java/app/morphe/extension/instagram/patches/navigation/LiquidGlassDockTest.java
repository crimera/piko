package app.morphe.extension.instagram.patches.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class LiquidGlassDockTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        Utils.setContext(context);
        SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK.key, true);
        SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK_EDGE_TO_EDGE.key, false);
        SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_HEIGHT.key, "100");
        SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_MAX_WIDTH.key, "100");
        SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_BUTTON_SPACING.key, "20");
        SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_FROST.key, "20");
        SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_RIM.key, "0");
    }

    @Test
    public void readsDefaultLowerCapsuleConfigWith20dpSpacing20PercentFrostAndZeroRim() {
        LiquidGlassDock.GlassConfig defaults = LiquidGlassDock.readConfig();
        assertTrue(defaults.capsuleShape);
        assertEquals(100, defaults.heightPercent);
        assertEquals(100, defaults.maxWidthPercent);
        assertEquals(20, defaults.buttonSpacingDp);
        assertEquals(20, defaults.frostPercent);
        assertEquals(0, defaults.rimPercent);
        assertEquals(0.20f, defaults.frost(), 0.0001f);
        assertEquals(0f, defaults.rim(), 0.0001f);
    }

    @Test
    public void clampsOutOfRangeGlassConfigValues() {
        SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK_EDGE_TO_EDGE.key, true);
        SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_HEIGHT.key, "999");
        SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_MAX_WIDTH.key, "10");
        SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_BUTTON_SPACING.key, "40");
        SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_FROST.key, "-5");
        SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_RIM.key, "150");

        LiquidGlassDock.GlassConfig config = LiquidGlassDock.readConfig();
        assertFalse(config.capsuleShape);
        assertEquals(135, config.heightPercent);
        assertEquals(65, config.maxWidthPercent);
        assertEquals(24, config.buttonSpacingDp);
        assertEquals(0, config.frostPercent);
        assertEquals(100, config.rimPercent);
    }

    @Test
    public void computesLuminanceAndDarkDetection() {
        assertTrue(LiquidGlassDock.isDarkColor(Color.BLACK));
        assertTrue(LiquidGlassDock.isDarkColor(0xFF191C1F));
        assertFalse(LiquidGlassDock.isDarkColor(Color.WHITE));
        assertFalse(LiquidGlassDock.isDarkColor(0xFFF3F5F7));
    }

    @Test
    public void computesJellyDeformationWhenApproachingAndRebounding() {
        float[] approaching = LiquidGlassDock.computeJellyDeltas(0.2f, 1.0f, 3.75f);
        assertTrue(approaching[0] > 0f);
        assertTrue(approaching[1] < 0f);

        float[] rebounding = LiquidGlassDock.computeJellyDeltas(1.2f, 1.0f, 3.75f);
        assertTrue(rebounding[0] < 0f);
        assertTrue(rebounding[1] > 0f);

        float[] settled = LiquidGlassDock.computeJellyDeltas(1.0f, 1.0f, 0f);
        assertEquals(0f, settled[0], 0.0001f);
        assertEquals(0f, settled[1], 0.0001f);
    }

    @Test
    public void defaultsToFloatingLowerCapsuleWithBottomLiftAnd20dpSpacing() {
        FrameLayout parent = new FrameLayout(context);
        LinearLayout tabBar = new LinearLayout(context);
        tabBar.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 196));
        tabBar.setClipToOutline(true);
        parent.addView(tabBar);

        InsetDrawable stockBg = new InsetDrawable(new ColorDrawable(0xFF191C1F), 16, 12, 16, 24);
        tabBar.setBackground(stockBg);
        tabBar.setPadding(24, 0, 24, 40);

        StateListDrawable pill = new StateListDrawable();
        pill.addState(new int[]{android.R.attr.state_selected}, new ColorDrawable(Color.WHITE));
        FrameLayout child0 = new FrameLayout(context);
        child0.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        child0.setBackground(pill);
        child0.setSelected(true);
        tabBar.addView(child0);

        FrameLayout child1 = new FrameLayout(context);
        child1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        tabBar.addView(child1);

        LiquidGlassDock.onFloatingTabBarStyled(null, tabBar);

        assertTrue(tabBar.getBackground() instanceof InsetDrawable);
        InsetDrawable wrapped = (InsetDrawable) tabBar.getBackground();
        assertTrue(wrapped.getDrawable() instanceof LiquidGlassDock.LiquidGlassCapsuleDrawable);

        Rect padding = new Rect();
        wrapped.getPadding(padding);
        // Bottom inset lifted by 12dp above screen edge (density=1 -> +12px), icons lifted equally
        assertEquals(new Rect(16, 12, 16, 36), padding);
        assertEquals(24, tabBar.getPaddingLeft());
        assertEquals(0, tabBar.getPaddingTop());
        assertEquals(24, tabBar.getPaddingRight());
        assertEquals(52, tabBar.getPaddingBottom());
        assertEquals(208, tabBar.getLayoutParams().height);
        assertFalse(tabBar.getClipToOutline());
        assertFalse(tabBar.getClipChildren());
        assertFalse(tabBar.getClipToPadding());
        assertFalse(parent.getClipChildren());
        assertFalse(child0.getBackground() instanceof StateListDrawable);
        assertNotNull(child0.getBackground());
        assertTrue(child0.getBackground().isStateful());
        assertTrue(LiquidGlassDock.onTabBarColorUpdated(tabBar, Color.WHITE));
        Drawable filtered = LiquidGlassDock.filterTabItemBackground(child0, new StateListDrawable());
        assertSame(child0.getBackground(), filtered);
        assertTrue(((ViewGroup.MarginLayoutParams) child0.getLayoutParams()).rightMargin > 0);
    }

    @Test
    public void switchesToEdgeToEdgeDockWhenEdgeToEdgeToggleIsEnabled() {
        SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK_EDGE_TO_EDGE.key, true);

        FrameLayout parent = new FrameLayout(context);
        LinearLayout tabBar = new LinearLayout(context);
        tabBar.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 196));
        parent.addView(tabBar);

        InsetDrawable stockBg = new InsetDrawable(new ColorDrawable(0xFF191C1F), 16, 12, 16, 24);
        tabBar.setBackground(stockBg);
        tabBar.setPadding(24, 0, 24, 40);

        LiquidGlassDock.onFloatingTabBarStyled(null, tabBar);

        assertTrue(tabBar.getBackground() instanceof LiquidGlassDock.LiquidGlassCapsuleDrawable);
        assertEquals(24, tabBar.getPaddingLeft());
        assertEquals(0, tabBar.getPaddingTop());
        assertEquals(24, tabBar.getPaddingRight());
        assertEquals(40, tabBar.getPaddingBottom());
        assertEquals(184, tabBar.getLayoutParams().height);
    }

    @Test
    public void leavesDockUntouchedWhenDisabledInSettings() {
        SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK.key, false);

        LinearLayout tabBar = new LinearLayout(context);
        Drawable stockBg = new InsetDrawable(new ColorDrawable(Color.BLACK), 10, 10, 10, 10);
        tabBar.setBackground(stockBg);

        LiquidGlassDock.onFloatingTabBarStyled(null, tabBar);
        assertSame(stockBg, tabBar.getBackground());
        assertFalse(LiquidGlassDock.onTabBarColorUpdated(tabBar, Color.WHITE));

        Drawable originalPill = new StateListDrawable();
        FrameLayout child = new FrameLayout(context);
        tabBar.addView(child);
        assertSame(originalPill, LiquidGlassDock.filterTabItemBackground(child, originalPill));
        assertFalse(LiquidGlassDock.shouldSuppressFloatingGradient());
        assertFalse(LiquidGlassDock.shouldForceFloatingTabBarStyle());
        assertEquals(180, LiquidGlassDock.adjustFloatingContentInset(null, 180));
    }

    @Test
    public void adjustsFloatingContentInsetAboveLiftedCapsule() {
        SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK.key, true);
        SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK_EDGE_TO_EDGE.key, false);
        assertTrue(LiquidGlassDock.shouldForceFloatingTabBarStyle());

        // Without Activity density falls back to 3f: + (12dp + 8dp) * 3 = +60px above stock inset
        assertEquals(240, LiquidGlassDock.adjustFloatingContentInset(null, 180));

        // Edge-to-edge dock mode uses 0 bottom lift
        SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK_EDGE_TO_EDGE.key, true);
        assertEquals(180, LiquidGlassDock.adjustFloatingContentInset(null, 180));
    }

    @Test
    public void adjustsReelsOverlayAndScrubberAboveCapsuleWhenDockVisible() {
        SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK.key, true);
        SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK_EDGE_TO_EDGE.key, false);
        SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK_REELS_LIFT.key, true);

        FrameLayout parent = new FrameLayout(context);
        LinearLayout tabBar = new LinearLayout(context);
        tabBar.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 196));
        parent.addView(tabBar);
        tabBar.setBackground(new InsetDrawable(new ColorDrawable(0xFF191C1F), 16, 12, 16, 24));
        tabBar.setPadding(24, 0, 24, 40);

        LiquidGlassDock.onFloatingTabBarStyled(null, tabBar);

        // Capsule dockTopFromBottom = 160 + 24 + 12 = 196, plus 8dp (8px at density=1) = 204px -> 204dp
        long adjustedDp = LiquidGlassDock.adjustReelsOverlayBottomDimen(Double.doubleToRawLongBits(0.0d));
        assertEquals(204.0d, Double.longBitsToDouble(adjustedDp), 0.01d);

        long pxTag = 0x7ff9000000000000L;
        long adjustedPx = LiquidGlassDock.adjustReelsOverlayBottomDimen(pxTag);
        assertEquals(pxTag | 204L, adjustedPx);

        // Turning off the Reels lift setting restores stock dims
        SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK_REELS_LIFT.key, false);
        assertEquals(0L, LiquidGlassDock.adjustReelsOverlayBottomDimen(0L));
        assertEquals(pxTag, LiquidGlassDock.adjustReelsOverlayBottomDimen(pxTag));

        // Hiding the dock restores stock dims even with setting enabled
        SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK_REELS_LIFT.key, true);
        tabBar.setVisibility(View.GONE);
        assertEquals(pxTag, LiquidGlassDock.adjustReelsOverlayBottomDimen(pxTag));
    }

    @Test
    public void shaderContainsExpectedUniforms() {
        assertNotNull(LiquidGlassDock.LIQUID_GLASS_REFRACTION_AGSL);
        assertTrue(LiquidGlassDock.LIQUID_GLASS_REFRACTION_AGSL.contains("uniform shader contents;"));
        assertTrue(LiquidGlassDock.LIQUID_GLASS_REFRACTION_AGSL.contains("uniform float2 uSize;"));
        assertTrue(LiquidGlassDock.LIQUID_GLASS_REFRACTION_AGSL.contains("uniform float uFrost;"));
        assertTrue(LiquidGlassDock.LIQUID_GLASS_REFRACTION_AGSL.contains("uniform float uRim;"));
        assertTrue(LiquidGlassDock.LIQUID_GLASS_REFRACTION_AGSL.contains("uniform float4 uInk;"));
    }
}
