package red.elevated.phmobile.privacy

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
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.content.edit
import org.xmlpull.v1.XmlPullParser
import java.io.File
import red.elevated.phmobile.R

/**
 * A custom name and icon (a disguise preset under another name, an icon from an installed icon pack, or an image):
 * what is saved about it, and how the icons are found and drawn. The app-list entry itself is a [HelperApp].
 *
 * Version 1.1 and older used a pinned home-screen shortcut for this; [dropShortcut] retires it.
 */
object CustomDisguise {
    private const val PREFS = "custom_disguise"
    private const val SHORTCUT_ID = "disguise"
    const val ICON_PX = 192

    /** 108 dp at 4x: an adaptive icon layer is the whole 108 dp square. */
    const val LAYER_PX = 432

    /**
     * An icon picture. [adaptive]: it is a whole 108 dp adaptive-icon layer (the launcher cuts its shape out of the
     * middle two thirds); otherwise it is a finished icon, shown as it is.
     */
    data class Picture(val bitmap: Bitmap, val adaptive: Boolean) {
        /** As a launcher shows it, for the recent-apps card. */
        fun visible(): Bitmap = if (!adaptive) bitmap else {
            val edge = bitmap.width / 6
            Bitmap.createBitmap(bitmap, edge, edge, bitmap.width - 2 * edge, bitmap.height - 2 * edge)
        }
    }

    data class Active(val name: String, val icon: Picture?)

    internal fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    internal fun iconFile(context: Context) = File(context.filesDir, "disguise_icon.png")

    /** The custom name/icon if one is in use, else null. */
    fun active(context: Context): Active? {
        val p = prefs(context)
        val name = p.getString("name", null)?.takeIf { p.getBoolean("on", false) } ?: return null
        val icon = iconFile(context).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        // Before 1.2 only the built-in icons were saved as whole layers, and those were the larger pictures.
        return Active(name, icon?.let { Picture(it, p.getBoolean("adaptive", it.width > ICON_PX)) })
    }

    /** Stops using the custom name and icon. The helper app's package is kept, so a later one updates it in place. */
    fun clear(context: Context) {
        if (!prefs(context).getBoolean("on", false)) return
        prefs(context).edit { remove("on"); remove("name"); remove("adaptive"); remove("fallback") }
        iconFile(context).delete()
        dropShortcut(context)
    }

    /**
     * The helper app is gone: forgets the custom name and returns the entry the app list showed before it, if known.
     */
    internal fun endHelper(context: Context): Disguise? {
        val before = prefs(context).getString("fallback", null)?.let { name -> Disguise.entries.firstOrNull { it.name == name } }
        clear(context)
        return before
    }

    /** Launchers keep pinned shortcuts, so the old one is greyed out with a message instead. */
    internal fun dropShortcut(context: Context) {
        runCatching { ShortcutManagerCompat.disableShortcuts(context, listOf(SHORTCUT_ID), context.applicationContext.getString(R.string.disguise_shortcut_removed)) }
    }

    // ---- Icon rendering ----

    /** A preset as a full-bleed adaptive bitmap (background colour + foreground layer). */
    fun presetBitmap(context: Context, d: Disguise): Bitmap {
        val size = LAYER_PX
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

    /**
     * Decodes a picked image into a whole icon layer: its centre square fills the part launchers show, so the image
     * takes the launcher's icon shape with no plate around it; the same image, larger, fills the hidden rim.
     */
    fun imageBitmap(context: Context, uri: Uri): Bitmap {
        val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > 1024) { val s = 1024f / longest; dec.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1)) }
        }
        val side = minOf(src.width, src.height)
        val out = Bitmap.createBitmap(LAYER_PX, LAYER_PX, Bitmap.Config.ARGB_8888)
        val from = Rect((src.width - side) / 2, (src.height - side) / 2, (src.width + side) / 2, (src.height + side) / 2)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawColor(android.graphics.Color.BLACK)
        canvas.drawBitmap(src, from, Rect(0, 0, LAYER_PX, LAYER_PX), paint)
        val edge = LAYER_PX / 6
        canvas.drawBitmap(src, from, Rect(edge, edge, LAYER_PX - edge, LAYER_PX - edge), paint)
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

    /**
     * A pack icon for the app entry. A pack's adaptive icon keeps its two layers, so the launcher shapes it like any
     * other app; a ready-drawn icon is used as it is.
     */
    @Suppress("DiscouragedApi")
    fun packPicture(context: Context, pkg: String, drawable: String): Picture? = runCatching {
        val res = context.packageManager.getResourcesForApplication(pkg)
        val id = res.getIdentifier(drawable, "drawable", pkg).takeIf { it != 0 } ?: res.getIdentifier(drawable, "mipmap", pkg)
        val d = if (id == 0) null else androidx.core.content.res.ResourcesCompat.getDrawable(res, id, null)
        when (d) {
            null -> null
            is android.graphics.drawable.AdaptiveIconDrawable -> {
                val bmp = Bitmap.createBitmap(LAYER_PX, LAYER_PX, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                listOfNotNull(d.background, d.foreground).forEach { it.setBounds(0, 0, LAYER_PX, LAYER_PX); it.draw(canvas) }
                Picture(bmp, true)
            }
            else -> Picture(drawableBitmap(d), false)
        }
    }.getOrNull()

    /** Default name for a pack icon: "google_calculator" → "Google Calculator". */
    fun prettyName(drawable: String): String =
        drawable.split('_', '-').filter { it.isNotBlank() }.joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
}
