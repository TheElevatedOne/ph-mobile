package red.elevated.phmobile.privacy

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.content.edit
import org.xmlpull.v1.XmlPullParser
import java.io.File

/**
 * A home-screen shortcut with any name and icon (a disguise preset, an icon from an installed icon pack, or an image).
 *
 * Android only lets an app change its app-list entry to one of the names/icons declared in the manifest, so a custom
 * name or icon is a pinned shortcut. The app-list entry is switched to a [Disguise] preset at the same time so the
 * real name doesn't show there either. Re-applying updates the same shortcut in place (fixed id).
 */
object CustomDisguise {
    private const val PREFS = "custom_disguise"
    private const val SHORTCUT_ID = "disguise"
    const val ICON_PX = 192

    /** Where the chosen icon came from. */
    sealed interface Source {
        data class Preset(val preset: Disguise) : Source
        data class Pack(val pack: String, val drawable: String) : Source
        data object Image : Source
    }

    data class Active(val name: String, val icon: Bitmap?)

    enum class Outcome { ASKED, UPDATED, REFUSED }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun iconFile(context: Context) = File(context.filesDir, "disguise_icon.png")

    /** The custom name/icon if one is in use, else null. */
    fun active(context: Context): Active? {
        val p = prefs(context)
        val name = p.getString("name", null)?.takeIf { p.getBoolean("on", false) } ?: return null
        val icon = iconFile(context).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        return Active(name, icon)
    }

    fun isSupported(context: Context) = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    /**
     * Pins (or updates) the shortcut, saves the choice and switches the app-list entry to [listEntry].
     */
    fun apply(context: Context, name: String, icon: Bitmap, adaptive: Boolean, listEntry: Disguise): Outcome {
        iconFile(context).outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
        prefs(context).edit { putBoolean("on", true); putString("name", name) }
        Disguise.apply(context, listEntry)
        val info = ShortcutInfoCompat.Builder(context, SHORTCUT_ID)
            .setShortLabel(name).setLongLabel(name)
            .setIcon(if (adaptive) IconCompat.createWithAdaptiveBitmap(icon) else IconCompat.createWithBitmap(icon))
            .setIntent(Intent(Intent.ACTION_MAIN).setComponent(ComponentName(context, "red.elevated.phmobile.MainActivity")))
            // Launchers that badge shortcuts use this entry's icon, so the badge shows the disguise, not the real app.
            .setActivity(listEntry.component(context))
            .build()
        val pinned = runCatching {
            ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED).any { it.id == SHORTCUT_ID }
        }.getOrDefault(false)
        return if (pinned) {
            // Already on the home screen: change it in place (re-enables it if it was turned off before).
            runCatching { ShortcutManagerCompat.enableShortcuts(context, listOf(info)) }
            if (ShortcutManagerCompat.updateShortcuts(context, listOf(info))) Outcome.UPDATED else Outcome.REFUSED
        } else {
            if (ShortcutManagerCompat.requestPinShortcut(context, info, null)) Outcome.ASKED else Outcome.REFUSED
        }
    }

    /** Stops using the custom shortcut. Launchers keep pinned shortcuts, so it is greyed out with a message instead. */
    fun clear(context: Context) {
        if (!prefs(context).getBoolean("on", false)) return
        prefs(context).edit { clear() }
        iconFile(context).delete()
        runCatching { ShortcutManagerCompat.disableShortcuts(context, listOf(SHORTCUT_ID), "Removed. Remove this shortcut from the home screen.") }
    }

    // ---- Icon rendering ----

    /** A preset as a full-bleed adaptive bitmap (background colour + foreground layer). */
    fun presetBitmap(context: Context, d: Disguise): Bitmap {
        val size = 432 // 108 dp at 4x: adaptive icons use the whole 108 dp square
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(d.background.toInt())
        ContextCompat.getDrawable(context, d.foreground)?.let { it.setBounds(0, 0, size, size); it.draw(canvas) }
        return bmp
    }

    fun drawableBitmap(d: Drawable, size: Int = ICON_PX): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, size, size)
        d.draw(Canvas(bmp))
        return bmp
    }

    /** Decodes a picked image and centre-crops it to a square icon. */
    fun imageBitmap(context: Context, uri: Uri): Bitmap {
        val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > 1024) { val s = 1024f / longest; dec.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1)) }
        }
        val side = minOf(src.width, src.height)
        val out = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
        val from = Rect((src.width - side) / 2, (src.height - side) / 2, (src.width + side) / 2, (src.height + side) / 2)
        Canvas(out).drawBitmap(src, from, Rect(0, 0, ICON_PX, ICON_PX), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    // ---- Icon packs ----

    data class IconPack(val pkg: String, val label: String)

    /** Launcher theme actions icon packs register (ADW, Nova, Apex, GO, Lawnchair and others read these). */
    private val PACK_ACTIONS = listOf(
        "org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.anddoes.launcher.THEME", "com.teslacoilsw.launcher.THEME",
        "com.gau.go.launcherex.theme", "com.fede.launcher.THEME_ICONPACK", "com.dlto.atom.launcher.THEME",
    )

    fun iconPacks(context: Context): List<IconPack> {
        val pm = context.packageManager
        return PACK_ACTIONS.flatMap { action ->
            runCatching { pm.queryIntentActivities(Intent(action), PackageManager.GET_META_DATA) }.getOrDefault(emptyList())
        }.map { it.activityInfo.packageName }.distinct().mapNotNull { pkg ->
            runCatching { IconPack(pkg, pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()) }.getOrNull()
        }.sortedBy { it.label.lowercase() }
    }

    /** Every icon a pack offers: from `drawable.xml` (its full list) or else `appfilter.xml`, as res/xml or an asset. */
    fun packIcons(context: Context, pkg: String): List<String> {
        val res = context.packageManager.getResourcesForApplication(pkg)
        val names = LinkedHashSet<String>()
        for (file in listOf("drawable", "appfilter")) {
            @Suppress("DiscouragedApi")
            val id = res.getIdentifier(file, "xml", pkg)
            val parser: XmlPullParser? = if (id != 0) res.getXml(id) else runCatching {
                val stream = res.assets.open("$file.xml")
                android.util.Xml.newPullParser().apply { setInput(stream, null) }
            }.getOrNull()
            parser ?: continue
            runCatching {
                while (parser.next() != XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType == XmlPullParser.START_TAG && parser.name == "item") {
                        parser.getAttributeValue(null, "drawable")?.takeIf { it.isNotBlank() }?.let(names::add)
                    }
                }
            }
            if (names.isNotEmpty()) break
        }
        return names.toList()
    }

    @Suppress("DiscouragedApi")
    fun packIcon(context: Context, pkg: String, drawable: String, size: Int = ICON_PX): Bitmap? = runCatching {
        val res = context.packageManager.getResourcesForApplication(pkg)
        val id = res.getIdentifier(drawable, "drawable", pkg).takeIf { it != 0 } ?: res.getIdentifier(drawable, "mipmap", pkg)
        if (id == 0) null else androidx.core.content.res.ResourcesCompat.getDrawable(res, id, null)?.let { drawableBitmap(it, size) }
    }.getOrNull()

    /** Default name for a pack icon: "google_calculator" → "Google Calculator". */
    fun prettyName(drawable: String): String =
        drawable.split('_', '-').filter { it.isNotBlank() }.joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
}
