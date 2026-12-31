package dev.mox.eq.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import dev.mox.eq.MainActivity

class IconVariant(val id: String, val name: String, val bg: Int, val fg: Int, val round: Boolean = false)

/** Built-in launcher icons are activity-aliases in the manifest; exactly one is enabled. A custom picture becomes a pinned shortcut. */
object AppIcons {
    val variants = listOf(
        IconVariant("Default", "Violet", 0xFF000000.toInt(), 0xFF9B7BFF.toInt()),
        IconVariant("Swiss", "Swiss", 0xFFFFFFFF.toInt(), 0xFFE2231A.toInt()),
        IconVariant("Amber", "Analog", 0xFF25272B.toInt(), 0xFFFFA62B.toInt()),
        IconVariant("Graphite", "Studio", 0xFF101214.toInt(), 0xFF3DDC84.toInt()),
        IconVariant("Glass", "Glass", 0xFF080E20.toInt(), 0xFF5EC8FF.toInt()),
        IconVariant("Bubble", "Bubble", 0xFF000000.toInt(), 0xFFFF5CC8.toInt(), round = true))

    fun apply(ctx: Context, index: Int) {
        val pm = ctx.packageManager
        fun set(i: Int, on: Boolean) = pm.setComponentEnabledSetting(ComponentName(ctx, "dev.mox.eq.Icon${variants[i].id}"),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        set(index, true)                                   // enable the new one first so a launcher icon always exists
        variants.indices.forEach { if (it != index) set(it, false) }
        Prefs.appIcon = index
        AppLog.add(0, "Launcher icon set to ${variants[index].name}", "UI")
    }

    /** Returns false when the launcher cannot pin shortcuts or the picture cannot be read. */
    fun custom(ctx: Context, uri: Uri): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)) return false
        val src = try { ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 }) } }
            catch (e: Exception) { null } ?: return false
        val n = 432
        val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(out); c.drawColor(Color.BLACK)
        val s = minOf(src.width, src.height)
        val m = n * .17f                                   // stay inside the adaptive-icon safe zone
        c.drawBitmap(src, Rect((src.width - s) / 2, (src.height - s) / 2, (src.width + s) / 2, (src.height + s) / 2), RectF(m, m, n - m, n - m), Paint(Paint.FILTER_BITMAP_FLAG))
        val sc = ShortcutInfoCompat.Builder(ctx, "mox-custom-${System.currentTimeMillis()}").setShortLabel("MOX-EQ")
            .setIcon(IconCompat.createWithAdaptiveBitmap(out)).setIntent(Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_MAIN)).build()
        AppLog.add(0, "Custom icon shortcut requested", "UI")
        return ShortcutManagerCompat.requestPinShortcut(ctx, sc, null)
    }
}
