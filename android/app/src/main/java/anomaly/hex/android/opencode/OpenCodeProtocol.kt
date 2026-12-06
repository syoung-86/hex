package anomaly.hex.android.opencode

import anomaly.hex.android.commands.VoiceCommand
import org.json.JSONArray
import org.json.JSONObject

/**
 * The wire format between the phone and OpenCode. It is deliberately small and
 * explicit: the phone sends what was said plus the actions it knows how to
 * run, and the reply is text to place and/or a bounded list of actions.
 *
 * Nothing here touches the network or the Android framework, so the encoding
 * and the parsing are unit tested off the phone.
 */
object OpenCodeProtocol {
    const val VERSION = 1

    /**
     * The only actions a reply may ask for. It is the same set the local
     * grammar can produce, so an answer from OpenCode can never do anything
     * the phone could not already do by itself.
     */
    val CAPABILITIES = listOf(
        "timer",
        "alarm",
        "open_app",
        "dial",
        "navigate",
        "search",
        "home",
        "back",
        "screenshot",
        "play_pause",
        "volume_up",
        "volume_down",
    )

    data class Request(
        val text: String,
        val device: String,
        val app: String?,
        val timezone: String,
    )

    data class Reply(
        val text: String,
        val insert: Boolean,
        val actions: List<VoiceCommand>,
    )

    fun encode(request: Request): String = JSONObject().apply {
        put("version", VERSION)
        put("text", request.text)
        put("device", request.device)
        put("app", request.app ?: JSONObject.NULL)
        put("timezone", request.timezone)
        put("capabilities", JSONArray(CAPABILITIES))
    }.toString()

    /**
     * A malformed body is an error, not an empty reply: a silent "nothing
     * happened" is the worst outcome for a button the person just pressed.
     */
    fun parse(body: String): Reply {
        val json = JSONObject(body)
        val text = json.optString("text").trim()
        val insert = json.optBoolean("insert", false)
        val raw = json.optJSONArray("actions") ?: JSONArray()
        val actions = ArrayList<VoiceCommand>(raw.length())
        for (index in 0 until raw.length()) {
            val action = action(raw.optJSONObject(index))
            if (action != null) actions += action
        }
        return Reply(text = text, insert = insert, actions = actions)
    }

    /**
     * One action object to a command. An unknown type, or a known type with
     * unusable arguments, is dropped: the reply is not a reason to run a
     * guessed action.
     */
    fun action(json: JSONObject?): VoiceCommand? {
        if (json == null) return null
        return when (json.optString("type")) {
            "timer" -> json.optInt("seconds", 0)
                .takeIf { it > 0 }
                ?.let { VoiceCommand.SetTimer(it) }

            "alarm" -> {
                val hour = json.optInt("hour", -1)
                val minute = json.optInt("minute", -1)
                if (hour in 0..23 && minute in 0..59) {
                    VoiceCommand.SetAlarm(hour, minute)
                } else {
                    null
                }
            }

            "open_app" -> named(json, "name")?.let { VoiceCommand.OpenApp(it) }
            "dial" -> named(json, "number")?.let { VoiceCommand.Dial(it) }
            "navigate" -> named(json, "place")?.let { VoiceCommand.Navigate(it) }
            "search" -> named(json, "query")?.let { VoiceCommand.Search(it) }
            "home" -> VoiceCommand.Home
            "back" -> VoiceCommand.Back
            "screenshot" -> VoiceCommand.Screenshot
            "play_pause" -> VoiceCommand.PlayPause
            "volume_up" -> VoiceCommand.VolumeUp
            "volume_down" -> VoiceCommand.VolumeDown
            else -> null
        }
    }

    private fun named(json: JSONObject, key: String): String? =
        json.optString(key).trim().takeIf { it.isNotEmpty() }
}
