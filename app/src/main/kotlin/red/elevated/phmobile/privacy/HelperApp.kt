package red.elevated.phmobile.privacy

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.Bitmap
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.StringRes
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import com.android.apksig.ApkSigner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import javax.security.auth.x500.X500Principal
import red.elevated.phmobile.R

/**
 * The app-list entry for a custom name and icon.
 *
 * Android has no call that renames an installed app: an app can only switch between the entries written into its
 * manifest (the [Disguise] presets). For any other name or picture this builds a tiny separate app that has them and
 * does nothing but open this one, asks Android to install it, and turns this app's own entries off. The template comes
 * from the `:stub` module; the key that signs it is made on the phone and never leaves it.
 */
object HelperApp {
    sealed interface Status {
        data object Idle : Status
        data object Working : Status
        /** Android is asking the user to allow the install or the removal. */
        data object Confirm : Status
        data class Done(val name: String) : Status
        data object Removed : Status
        data class Failed(@StringRes val text: Int, val detail: String? = null) : Status
    }

    val status = MutableStateFlow<Status>(Status.Idle)

    private const val KEY = "helper_app"
    private const val MAIN = "red.elevated.phmobile.MainActivity"
    internal const val INSTALL = "red.elevated.phmobile.HELPER_INSTALLED"
    internal const val REMOVE = "red.elevated.phmobile.HELPER_REMOVED"

    private fun prefs(context: Context) = CustomDisguise.prefs(context)
    private fun pendingIcon(context: Context) = File(context.filesDir, "disguise_icon.pending.png")

    /** The helper app's package, once one has been made. */
    fun packageName(context: Context): String? = prefs(context).getString("helper", null)

    fun installed(context: Context): Boolean = packageName(context)?.let { pkg ->
        runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess
    } ?: false

    /** Builds the helper app for [name] and [icon] and hands it to Android; the result arrives in [status]. */
    suspend fun apply(context: Context, name: String, icon: CustomDisguise.Picture) = withContext(Dispatchers.IO) {
        status.value = Status.Working
        runCatching {
            // The same package and key again, so a new name or icon updates the entry in place.
            val pkg = packageName(context)?.takeIf { keyStore().containsAlias(KEY) } ?: newPackageName()
            val png = ByteArrayOutputStream().also { icon.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            val apk = build(context, pkg, name, png, icon.adaptive)
            pendingIcon(context).writeBytes(png)
            prefs(context).edit(commit = true) {
                putString("pending_name", name); putString("pending_pkg", pkg); putBoolean("pending_adaptive", icon.adaptive)
            }
            install(context, apk, pkg)
        }.onFailure {
            red.elevated.phmobile.data.AppLog.e("HelperApp", "build/install failed", it)
            status.value = Status.Failed(R.string.disguise_failed, it.javaClass.simpleName)
        }
    }

    /** Asks Android to uninstall the helper app, if there is one. */
    fun remove(context: Context) {
        val pkg = packageName(context)?.takeIf { installed(context) } ?: return
        runCatching {
            context.packageManager.packageInstaller.uninstall(pkg, statusIntent(context, REMOVE, 0).intentSender)
        }
    }

    private fun newPackageName(): String {
        val letters = ('a'..'z').toList()
        val random = SecureRandom()
        return "app.entry." + (1..8).map { letters[random.nextInt(letters.size)] }.joinToString("")
    }

    private fun build(context: Context, pkg: String, name: String, png: ByteArray, adaptive: Boolean): File {
        val dir = File(context.cacheDir, "helper").apply { mkdirs() }
        val unsigned = File(dir, "unsigned.apk")
        val signed = File(dir, "entry.apk")
        val strings = mapOf(
            "app.entry.placeholder" to pkg,
            "__LABEL__" to name,
            "__TARGET__" to ComponentName(context.packageName, MAIN).flattenToString(),
        )
        context.assets.open("helper/${if (adaptive) "adaptive" else "plain"}.apk").use { template ->
            unsigned.outputStream().use { StubApk.fill(template, it, strings, png) }
        }
        val (key, certificate) = signingKey()
        signed.delete()
        ApkSigner.Builder(listOf(ApkSigner.SignerConfig.Builder("entry", key, listOf(certificate)).build()))
            .setInputApk(unsigned).setOutputApk(signed)
            .setV1SigningEnabled(false).setV2SigningEnabled(true).setV3SigningEnabled(false).setV4SigningEnabled(false)
            .setMinSdkVersion(Build.VERSION_CODES.Q)
            .build().sign()
        unsigned.delete()
        return signed
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    /** The phone's own key for helper apps (kept in the Android Keystore, so only this app can sign an update). */
    private fun signingKey(): Pair<PrivateKey, X509Certificate> {
        val store = keyStore()
        if (!store.containsAlias(KEY)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(
                    KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .setCertificateSubject(X500Principal("CN=Android"))
                        .build(),
                )
            }.generateKeyPair()
        }
        return (store.getKey(KEY, null) as PrivateKey) to (store.getCertificate(KEY) as X509Certificate)
    }

    private fun install(context: Context, apk: File, pkg: String) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkg)
            setSize(apk.length())
            // Android 12+: a later change of name or icon may then go through without another question.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setPackageSource(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            session.commit(statusIntent(context, INSTALL, id).intentSender)
        }
    }

    private fun statusIntent(context: Context, action: String, id: Int): PendingIntent = PendingIntent.getBroadcast(
        context, id, Intent(context, HelperStatusReceiver::class.java).setAction(action),
        // Mutable: Android adds the result to it. It names this app's own receiver, so nobody else can answer.
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    /** Android installed the helper app: it is the app's entry from now on. */
    internal fun onInstalled(context: Context) {
        val p = prefs(context)
        val name = p.getString("pending_name", null) ?: return
        val pkg = p.getString("pending_pkg", null) ?: return
        pendingIcon(context).takeIf { it.exists() }?.let { it.copyTo(CustomDisguise.iconFile(context), overwrite = true); it.delete() }
        // What the app list showed until now comes back if the helper app is ever removed.
        val before = Disguise.enabled(context)
        p.edit(commit = true) {
            putBoolean("on", true); putString("name", name); putString("helper", pkg)
            putBoolean("adaptive", p.getBoolean("pending_adaptive", false))
            if (before != null) putString("fallback", before.name)
            remove("pending_name"); remove("pending_pkg"); remove("pending_adaptive")
        }
        CustomDisguise.dropShortcut(context)
        Disguise.hideAll(context)
        status.value = Status.Done(name)
    }

    internal fun onRemoved(context: Context) {
        Disguise.ensureEntry(context)
        status.value = Status.Removed
    }

    internal fun onFailed(context: Context, action: String, why: Status.Failed) {
        if (action == INSTALL) {
            prefs(context).edit { remove("pending_name"); remove("pending_pkg"); remove("pending_adaptive") }
            pendingIcon(context).delete()
        }
        status.value = why
    }
}

/** Android's answer to an install or uninstall of the helper app. Not exported: only this app's own request reaches it. */
class HelperStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                HelperApp.status.value = HelperApp.Status.Confirm
                val ask = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                runCatching { context.startActivity(ask!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { HelperApp.onFailed(context, action, HelperApp.Status.Failed(R.string.disguise_refused_question)) }
            }
            PackageInstaller.STATUS_SUCCESS -> if (action == HelperApp.INSTALL) HelperApp.onInstalled(context) else HelperApp.onRemoved(context)
            PackageInstaller.STATUS_FAILURE_ABORTED -> HelperApp.onFailed(context, action,
                HelperApp.Status.Failed(if (action == HelperApp.INSTALL) R.string.disguise_not_installed else R.string.disguise_kept))
            else -> {
                val reason = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                HelperApp.onFailed(context, action, HelperApp.Status.Failed(if (reason == null) R.string.disguise_refused else R.string.disguise_refused_reason, reason))
            }
        }
    }
}

/**
 * After an update of this app, or when the helper app is uninstalled, makes sure the app still has an entry in the
 * app list (see [Disguise.ensureEntry]). Both broadcasts can only be sent by Android.
 */
class PackageEventsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // An intent can also be addressed to this class, without one of the two.
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED || intent.action == Intent.ACTION_PACKAGE_FULLY_REMOVED) Disguise.ensureEntry(context)
    }
}
