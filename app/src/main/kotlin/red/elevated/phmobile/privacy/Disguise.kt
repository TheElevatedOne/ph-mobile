package red.elevated.phmobile.privacy

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import red.elevated.phmobile.R

/**
 * The launcher name and icon. Each option is an `<activity-alias>` of MainActivity in the manifest. One is enabled,
 * or none while a helper app carries a custom name and icon ([HelperApp]). The disguise icons are the app's own
 * drawings (generic calculator, camera…), not other apps' icons.
 *
 * Every entry is off in the manifest and the app turns one on itself ([ensureEntry]). Android 10+ puts an
 * "App info" entry in the app list for any app that turns off an entry which the manifest had on, so this is the
 * only way the app can leave the app list to its helper app.
 */
enum class Disguise(val alias: String, @StringRes val label: Int, @DrawableRes val foreground: Int, val background: Long) {
    NONE("Launcher", R.string.app_name, R.drawable.ic_launcher_foreground, 0xFF000000),
    CALCULATOR("LauncherCalculator", R.string.disguise_calculator, R.drawable.ic_disguise_calculator_foreground, 0xFF26282C),
    CAMERA("LauncherCamera", R.string.disguise_camera, R.drawable.ic_disguise_camera_foreground, 0xFF1F2933),
    GALLERY("LauncherGallery", R.string.disguise_gallery, R.drawable.ic_disguise_gallery_foreground, 0xFF0F3D5C),
    NOTES("LauncherNotes", R.string.disguise_notes, R.drawable.ic_disguise_notes_foreground, 0xFF3A2E1F);

    fun component(context: Context) = ComponentName(context.packageName, "red.elevated.phmobile.$alias")

    companion object {
        /** The entry that is switched on, or null when there is none (the helper app is the entry, or a first start). */
        fun enabled(context: Context): Disguise? {
            val pm = context.packageManager
            return entries.firstOrNull { pm.getComponentEnabledSetting(it.component(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED }
        }

        fun current(context: Context): Disguise = enabled(context) ?: NONE

        /**
         * Gives the app an entry in the app list when it has none: on the first start, after an update from a
         * version whose normal entry was on in the manifest, and when the helper app was uninstalled.
         */
        fun ensureEntry(context: Context) {
            if (enabled(context) != null) return
            if (CustomDisguise.active(context) != null && HelperApp.installed(context)) return
            apply(context, CustomDisguise.endHelper(context) ?: NONE)
        }

        /** No entry of this app's own: the helper app is the only one. */
        fun hideAll(context: Context) {
            val pm = context.packageManager
            entries.forEach {
                pm.setComponentEnabledSetting(it.component(context), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
        }

        /** The name the app shows itself under (notifications, recent apps). */
        fun label(context: Context): String = CustomDisguise.active(context)?.name ?: context.getString(current(context).label)

        /** True when the app shows under any name but its own (a preset or a custom name). */
        fun isDisguised(context: Context): Boolean = current(context) != NONE || CustomDisguise.active(context) != null

        fun apply(context: Context, target: Disguise) {
            val pm = context.packageManager
            // Enable the new entry first so there is never a moment without a launcher icon.
            pm.setComponentEnabledSetting(target.component(context), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            entries.filter { it != target }.forEach {
                pm.setComponentEnabledSetting(it.component(context), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
        }

        /** Recent-apps card: the disguise's name and icon instead of the manifest's. */
        fun applyTaskDescription(activity: Activity) {
            val custom = CustomDisguise.active(activity)
            val label = custom?.name ?: activity.getString(current(activity).label)
            if (custom?.icon != null) {
                @Suppress("DEPRECATION")
                activity.setTaskDescription(ActivityManager.TaskDescription(label, custom.icon.visible()))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.setTaskDescription(ActivityManager.TaskDescription.Builder().setLabel(label).build())
            } else {
                @Suppress("DEPRECATION")
                activity.setTaskDescription(ActivityManager.TaskDescription(label, null as android.graphics.Bitmap?))
            }
        }
    }
}
