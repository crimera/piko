package app.morphe.extension.instagram.patches.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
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
        SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_STYLE.key, "frosted");
    }

    @Test
    public void resolvesStylesAndFallsBackToFrosted() {
        assertEquals(LiquidGlassDock.GlassStyle.CLEAR, LiquidGlassDock.resolveStyle("clear"));
        assertEquals(LiquidGlassDock.GlassStyle.FROSTED, LiquidGlassDock.resolveStyle("frosted"));
        assertEquals(LiquidGlassDock.GlassStyle.SMOKED, LiquidGlassDock.resolveStyle("SMOKED"));
        assertEquals(LiquidGlassDock.GlassStyle.FROSTED, LiquidGlassDock.resolveStyle("unknown"));
        assertEquals(LiquidGlassDock.GlassStyle.FROSTED, LiquidGlassDock.resolveStyle(null));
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
    public void wrapsFloatingCapsulePreservingInsetsAndHandlesColorUpdates() {
        FrameLayout parent = new FrameLayout(context);
        LinearLayout tabBar = new LinearLayout(context);
        parent.addView(tabBar);

        InsetDrawable stockBg = new InsetDrawable(new ColorDrawable(0xFF191C1F), 16, 12, 16, 24);
        tabBar.setBackground(stockBg);

        StateListDrawable pill = new StateListDrawable();
        pill.addState(new int[]{android.R.attr.state_selected}, new GradientDrawable());
        FrameLayout child0 = new FrameLayout(context);
        child0.setBackground(pill);
        child0.setSelected(true);
        tabBar.addView(child0);

        LiquidGlassDock.onFloatingTabBarStyled(null, tabBar);

        assertTrue(tabBar.getBackground() instanceof InsetDrawable);
        InsetDrawable wrapped = (InsetDrawable) tabBar.getBackground();
        assertTrue(wrapped.getDrawable() instanceof LiquidGlassDock.LiquidGlassCapsuleDrawable);

        Rect padding = new Rect();
        wrapped.getPadding(padding);
        assertEquals(new Rect(16, 12, 16, 24), padding);
        assertNull(child0.getBackground());
        assertTrue(LiquidGlassDock.onTabBarColorUpdated(tabBar, Color.WHITE));
        assertNull(LiquidGlassDock.filterTabItemBackground(child0, new StateListDrawable()));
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
    }

    @Test
    public void shaderContainsExpectedUniforms() {
        assertNotNull(LiquidGlassDock.LIQUID_GLASS_REFRACTION_AGSL);
        assertTrue(LiquidGlassDock.LIQUID_GLASS_REFRACTION_AGSL.contains("uniform shader contents;"));
        assertTrue(LiquidGlassDock.LIQUID_GLASS_REFRACTION_AGSL.contains("uniform float2 uSize;"));
        assertTrue(LiquidGlassDock.LIQUID_GLASS_REFRACTION_AGSL.contains("uniform float uFrost;"));
        assertTrue(LiquidGlassDock.LIQUID_GLASS_REFRACTION_AGSL.contains("uniform float4 uInk;"));
    }
}
