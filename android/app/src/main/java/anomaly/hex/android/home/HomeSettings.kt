package anomaly.hex.android.home

import android.content.Context

/**
 * Where the home service lives. Separate from the OpenCode endpoint on purpose:
 * one is an agent, the other is state. Both are just URLs in private prefs.
 */
object HomeSettings {
    private const val PREFS = "hex.home"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_URL = "base_url"
    private const val KEY_TOKEN = "token"

    data class Config(
        val enabled: Boolean = false,
        val baseUrl: String = "",
        val token: String = "",
    ) {
        val configured: Boolean
            get() {
                if (!enabled) return false
                val url = baseUrl.trim()
                return url.startsWith("http://", ignoreCase = true) ||
                    url.startsWith("https://", ignoreCase = true)
            }

        fun endpoint(path: String): String = baseUrl.trim().trimEnd('/') + path
    }

    fun load(context: Context): Config {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Config(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            baseUrl = prefs.getString(KEY_URL, "").orEmpty(),
            token = prefs.getString(KEY_TOKEN, "").orEmpty(),
        )
    }

    fun save(context: Context, config: Config) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, config.enabled)
            .putString(KEY_URL, config.baseUrl.trim())
            .putString(KEY_TOKEN, config.token.trim())
            .apply()
    }
}
