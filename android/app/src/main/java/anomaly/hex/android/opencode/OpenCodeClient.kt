package anomaly.hex.android.opencode

import android.content.Context
import android.os.Build
import anomaly.hex.android.DebugLog
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.TimeZone

/**
 * The only network call in Hex. It is reached from the ask button and from
 * nowhere else: dictation, commands, and insertion never touch it, so the
 * phone still dictates with the radio off.
 */
object OpenCodeClient {
    sealed interface Result {
        data class Ok(val reply: OpenCodeProtocol.Reply) : Result
        data class Err(val message: String) : Result
    }

    private const val CONNECT_MS = 8_000
    private const val READ_MS = 90_000
    private const val MAX_BODY = 64 * 1024

    fun ask(context: Context, text: String, app: String?): Result {
        val config = OpenCodeSettings.load(context)
        if (!config.configured) return Result.Err("OpenCode isn't set up")

        val body = OpenCodeProtocol.encode(
            OpenCodeProtocol.Request(
                text = text,
                device = Build.MODEL ?: "Android",
                app = app,
                timezone = TimeZone.getDefault().id,
            ),
        )
        val started = System.nanoTime()

        val connection = try {
            URL(config.endpoint.trim()).openConnection() as HttpURLConnection
        } catch (error: Exception) {
            DebugLog.log("OpenCode", "bad address: ${error.javaClass.simpleName}")
            return Result.Err("That address isn't usable")
        }

        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = CONNECT_MS
            connection.readTimeout = READ_MS
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json")
            if (config.token.isNotBlank()) {
                connection.setRequestProperty("Authorization", "Bearer ${config.token}")
            }
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = connection.responseCode
            val stream = if (code in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val response = stream?.use { it.readBounded() }.orEmpty()
            val elapsed = (System.nanoTime() - started) / 1_000_000

            if (code !in 200..299) {
                DebugLog.log("OpenCode", "HTTP $code in $elapsed ms")
                return Result.Err("OpenCode answered $code")
            }

            val reply = try {
                OpenCodeProtocol.parse(response)
            } catch (error: Exception) {
                DebugLog.log("OpenCode", "unreadable reply: ${error.javaClass.simpleName}")
                return Result.Err("OpenCode sent something Hex can't read")
            }
            // Status and size only: the body may be anything the person said.
            DebugLog.log("OpenCode", "ok in $elapsed ms, ${response.length} B")
            Result.Ok(reply)
        } catch (error: Exception) {
            val elapsed = (System.nanoTime() - started) / 1_000_000
            DebugLog.log("OpenCode", "failed in $elapsed ms: ${error.javaClass.simpleName}")
            Result.Err(named(error))
        } finally {
            connection.disconnect()
        }
    }

    private fun InputStream.readBounded(): String {
        val buffer = ByteArray(4096)
        val out = java.io.ByteArrayOutputStream()
        while (out.size() < MAX_BODY) {
            val read = read(buffer, 0, minOf(buffer.size, MAX_BODY - out.size()))
            if (read <= 0) break
            out.write(buffer, 0, read)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun named(error: Exception): String = when (error) {
        is SocketTimeoutException -> "OpenCode timed out"
        is UnknownHostException -> "Can't find that address"
        is ConnectException -> "Can't connect to OpenCode"
        else -> "OpenCode request failed"
    }
}
