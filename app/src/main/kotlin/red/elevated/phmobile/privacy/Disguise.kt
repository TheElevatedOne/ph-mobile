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
 * The launcher name and icon. Each option is an `<activity-alias>` of MainActivity in the manifest; exactly one is
 * enabled. The disguise icons are the app's own drawings (generic calculator, camera…), not other apps' icons.
 */
enum class Disguise(val alias: String, @StringRes val label: Int, @DrawableRes val foreground: Int, val background: Long) {
    NONE("Launcher", R.string.app_name, R.drawable.ic_launcher_foreground, 0xFF000000),
    CALCULATOR("LauncherCalculator", R.string.disguise_calculator, R.drawable.ic_disguise_calculator_foreground, 0xFF26282C),
    CAMERA("LauncherCamera", R.string.disguise_camera, R.drawable.ic_disguise_camera_foreground, 0xFF1F2933),
    GALLERY("LauncherGallery", R.string.disguise_gallery, R.drawable.ic_disguise_gallery_foreground, 0xFF0F3D5C),
    NOTES("LauncherNotes", R.string.disguise_notes, R.drawable.ic_disguise_notes_foreground, 0xFF3A2E1F);

    fun component(context: Context) = ComponentName(context.packageName, "red.elevated.phmobile.$alias")

    companion object {
        fun current(context: Context): Disguise {
            val pm = context.packageManager
            return entries.firstOrNull { d ->
                when (pm.getComponentEnabledSetting(d.component(context))) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    // Manifest default: only the normal launcher entry is enabled.
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> d == NONE
                    else -> false
                }
            } ?: NONE
        }

        /** The name the app shows itself under (notifications, recent apps). */
        fun label(context: Context): String = CustomDisguise.active(context)?.name ?: context.getString(current(context).label)

        /** True when the app shows under any name but its own (a preset or a custom shortcut). */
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
                activity.setTaskDescription(ActivityManager.TaskDescription(label, custom.icon))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.setTaskDescription(ActivityManager.TaskDescription.Builder().setLabel(label).build())
            } else {
                @Suppress("DEPRECATION")
                activity.setTaskDescription(ActivityManager.TaskDescription(label, null as android.graphics.Bitmap?))
            }
        }
    }
}
