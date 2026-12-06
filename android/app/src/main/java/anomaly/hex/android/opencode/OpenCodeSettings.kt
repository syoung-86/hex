package anomaly.hex.android.opencode

import android.content.Context

/**
 * The one place the OpenCode endpoint lives. Off until the person sets an
 * address, and stored in this app's private preferences (a personal build, one
 * phone, no account). Dictation never reads this file; only the ask button
 * does.
 */
object OpenCodeSettings {
    private const val PREFS = "hex.opencode"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_ENDPOINT = "endpoint"
    private const val KEY_TOKEN = "token"

    data class Config(
        val enabled: Boolean = false,
        val endpoint: String = "",
        val token: String = "",
    ) {
        /** On, given an address, and pointing at an HTTP(S) URL. */
        val configured: Boolean
            get() {
                if (!enabled) return false
                val url = endpoint.trim()
                return url.startsWith("http://", ignoreCase = true) ||
                    url.startsWith("https://", ignoreCase = true)
            }
    }

    fun load(context: Context): Config {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Config(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            endpoint = prefs.getString(KEY_ENDPOINT, "").orEmpty(),
            token = prefs.getString(KEY_TOKEN, "").orEmpty(),
        )
    }

    fun save(context: Context, config: Config) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, config.enabled)
            .putString(KEY_ENDPOINT, config.endpoint.trim())
            .putString(KEY_TOKEN, config.token.trim())
            .apply()
    }
}
