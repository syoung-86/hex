package anomaly.hex.android.opencode

import anomaly.hex.android.commands.VoiceCommand
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeProtocolTest {
    private fun request(text: String = "set a timer for ten minutes", app: String? = null) =
        OpenCodeProtocol.Request(
            text = text,
            device = "Pixel 9a",
            app = app,
            timezone = "Europe/London",
        )

    @Test
    fun `encode carries the utterance, device, timezone, and capabilities`() {
        val json = JSONObject(OpenCodeProtocol.encode(request(app = "com.whatsapp")))

        assertEquals(OpenCodeProtocol.VERSION, json.getInt("version"))
        assertEquals("set a timer for ten minutes", json.getString("text"))
        assertEquals("Pixel 9a", json.getString("device"))
        assertEquals("com.whatsapp", json.getString("app"))
        assertEquals("Europe/London", json.getString("timezone"))
        val capabilities = json.getJSONArray("capabilities")
        assertEquals(OpenCodeProtocol.CAPABILITIES.size, capabilities.length())
        assertEquals("timer", capabilities.getString(0))
    }

    @Test
    fun `a null app is written as JSON null, not the string null`() {
        val json = JSONObject(OpenCodeProtocol.encode(request(app = null)))
        assertTrue(json.isNull("app"))
    }

    @Test
    fun `parse reads text, insert, and actions in order`() {
        val reply = OpenCodeProtocol.parse(
            """
            {
              "text": "Set a ten-minute timer.",
              "insert": true,
              "actions": [
                {"type": "timer", "seconds": 600},
                {"type": "open_app", "name": "Chrome"}
              ]
            }
            """.trimIndent(),
        )

        assertEquals("Set a ten-minute timer.", reply.text)
        assertTrue(reply.insert)
        assertEquals(
            listOf(VoiceCommand.SetTimer(600), VoiceCommand.OpenApp("Chrome")),
            reply.actions,
        )
    }

    @Test
    fun `insert defaults to false so an answer is not typed by accident`() {
        val reply = OpenCodeProtocol.parse("""{"text": "hello"}""")
        assertFalse(reply.insert)
        assertTrue(reply.actions.isEmpty())
    }

    @Test
    fun `unknown actions are dropped instead of guessed`() {
        val reply = OpenCodeProtocol.parse(
            """
            {
              "text": "",
              "actions": [
                {"type": "delete_everything"},
                {"type": "timer"},
                {"type": "alarm", "hour": 25, "minute": 0},
                {"type": "open_app", "name": "  "},
                {"type": "home"}
              ]
            }
            """.trimIndent(),
        )

        assertEquals(listOf(VoiceCommand.Home), reply.actions)
    }

    @Test
    fun `every capability maps to a command`() {
        val cases = mapOf(
            """{"type":"alarm","hour":7,"minute":30}""" to VoiceCommand.SetAlarm(7, 30),
            """{"type":"dial","number":"5551234"}""" to VoiceCommand.Dial("5551234"),
            """{"type":"navigate","place":"home"}""" to VoiceCommand.Navigate("home"),
            """{"type":"search","query":"weather"}""" to VoiceCommand.Search("weather"),
            """{"type":"back"}""" to VoiceCommand.Back,
            """{"type":"screenshot"}""" to VoiceCommand.Screenshot,
            """{"type":"play_pause"}""" to VoiceCommand.PlayPause,
            """{"type":"volume_up"}""" to VoiceCommand.VolumeUp,
            """{"type":"volume_down"}""" to VoiceCommand.VolumeDown,
        )

        cases.forEach { (json, expected) ->
            assertEquals(expected, OpenCodeProtocol.action(JSONObject(json)))
        }
    }

    @Test
    fun `a malformed body throws so the caller can say it could not read it`() {
        val error = runCatching { OpenCodeProtocol.parse("not json") }.exceptionOrNull()
        assertTrue(error != null)
    }

    @Test
    fun `an empty action is null`() {
        assertNull(OpenCodeProtocol.action(null))
    }
}
