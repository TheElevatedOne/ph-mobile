package red.elevated.phmobile.data

/**
 * A stable, non-reversible name for an account, used to keep each account's data apart on the device (file names,
 * preference keys, download owners). Signed out has its own key. The username itself is never written out this way.
 */
object AccountKey {
    const val SIGNED_OUT = "signedout"

    fun of(account: String?): String {
        if (account == null) return SIGNED_OUT
        val d = java.security.MessageDigest.getInstance("SHA-256").digest(account.lowercase().toByteArray())
        return "a" + d.take(12).joinToString("") { "%02x".format(it) }
    }
}
