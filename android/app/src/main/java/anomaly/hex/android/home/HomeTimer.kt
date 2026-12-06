package anomaly.hex.android.home

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** One active timer as the Pi reports it. */
data class HomeTimer(
    val id: Int,
    val label: String,
    val dueAtMillis: Long,
    val durationSeconds: Int,
)

object HomeTimers {
    /**
     * Parse `GET /api/timers`. A row with a bad time is dropped rather than
     * scheduled at the wrong moment.
     */
    fun parse(body: String): List<HomeTimer> {
        val root = JSONObject(body)
        val rows: JSONArray = root.optJSONArray("timers") ?: JSONArray()
        val result = ArrayList<HomeTimer>(rows.length())
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val id = row.optInt("id", -1)
            if (id <= 0) continue
            val due = row.optString("due_at")
            val millis = try {
                Instant.parse(due).toEpochMilli()
            } catch (_: Exception) {
                continue
            }
            result += HomeTimer(
                id = id,
                label = row.optString("label").ifBlank { "Timer" },
                dueAtMillis = millis,
                durationSeconds = row.optInt("duration_seconds", 0),
            )
        }
        return result
    }
}
