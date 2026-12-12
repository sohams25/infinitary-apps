package com.getinfinitary.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.hypot

/**
 * The captain's ask: the launcher icon feels native, so the mark sits inside the 66 dp safe zone of the 108 dp layers
 * (what every launcher mask, circle to squircle, leaves visible), and Android 13's themed icons get a layer of their own.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35])
class LauncherIconTest {
    private val context: Application = ApplicationProvider.getApplicationContext()

    // Android's adaptive icon guide: 108 dp layers, of which a 66 dp circle is never masked away.
    private val layerDp = 108
    private val safeZoneRadiusDp = 33
    private val pxPerDp = 4

    @Test
    fun `the manifest names the adaptive icon as the app's icon`() {
        assertEquals(R.mipmap.ic_launcher, context.packageManager.getApplicationInfo(context.packageName, 0).icon)
    }

    @Test
    fun `the mark of both the colored and the themed layer stays inside the safe zone`() {
        val icon = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        val monochrome = checkNotNull(icon.monochrome) { "the icon has no monochrome layer for themed icons" }
        for (layer in listOf(icon.foreground, monochrome)) {
            val ink = ink(layer, layerDp * pxPerDp)
            assertTrue("the layer draws a mark", ink.isNotEmpty())
            val farthest = ink.maxOf { (x, y) -> hypot(x - layerDp * pxPerDp / 2.0, y - layerDp * pxPerDp / 2.0) }
            assertTrue("mark reaches ${farthest / pxPerDp} dp from the center", farthest <= safeZoneRadiusDp * pxPerDp)
        }
    }

    @Test
    fun `the notification icon keeps its mark inside the status bar's canvas`() {
        val ink = ink(context.getDrawable(R.drawable.ic_stat_infinitary)!!, 24 * pxPerDp)
        assertTrue("the icon draws a mark", ink.isNotEmpty())
        assertTrue("mark leaves under 1 dp of margin on the 24 dp canvas", ink.all { (x, y) -> x in 4..92 && y in 4..92 })
    }

    /** The pixels of [drawable] drawn into a [sizePx] square that are not transparent. */
    private fun ink(drawable: Drawable, sizePx: Int): List<Pair<Int, Int>> {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(Canvas(bitmap))
        return buildList {
            for (y in 0 until sizePx) for (x in 0 until sizePx) if (bitmap.getPixel(x, y) ushr 24 != 0) add(x to y)
        }
    }
}
