package anomaly.hex.android.home

import android.content.Context
import anomaly.hex.android.DebugLog
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/**
 * The only calls Hex makes to the home service. Like the OpenCode client it is
 * never on the main thread and never logs what was said, only status and size.
 */
object HomeClient {
    sealed interface Result<out T> {
        data class Ok<T>(val value: T) : Result<T>
        data class Err(val message: String) : Result<Nothing>
    }

    private const val CONNECT_MS = 5_000
    private const val READ_MS = 10_000
    private const val MAX_BODY = 256 * 1024

    fun fetchActive(context: Context): Result<List<HomeTimer>> =
        fetchActive(HomeSettings.load(context))

    fun fetchActive(config: HomeSettings.Config): Result<List<HomeTimer>> =
        when (val body = request(config, "GET", "/api/timers?state=active", null)) {
            is Result.Err -> body
            is Result.Ok -> try {
                Result.Ok(HomeTimers.parse(body.value))
            } catch (error: Exception) {
                DebugLog.log("Home", "bad timer list: ${error.javaClass.simpleName}")
                Result.Err("Home sent something Hex can't read")
            }
        }

    fun ack(context: Context, id: Int, state: String = "fired"): Result<Unit> {
        val config = HomeSettings.load(context)
        val body = """{"state":"$state"}"""
        return when (request(config, "POST", "/api/timers/$id/ack", body)) {
            is Result.Err -> Result.Err("ack failed")
            is Result.Ok -> Result.Ok(Unit)
        }
    }

    fun health(config: HomeSettings.Config): Result<String> =
        request(config, "GET", "/api/health", null)

    private fun request(
        config: HomeSettings.Config,
        method: String,
        path: String,
        body: String?,
    ): Result<String> {
        if (!config.configured) return Result.Err("Home isn't set up")
        val started = System.nanoTime()
        val connection = try {
            URL(config.endpoint(path)).openConnection() as HttpURLConnection
        } catch (error: Exception) {
            DebugLog.log("Home", "bad address: ${error.javaClass.simpleName}")
            return Result.Err("That address isn't usable")
        }

        return try {
            connection.requestMethod = method
            connection.connectTimeout = CONNECT_MS
            connection.readTimeout = READ_MS
            connection.setRequestProperty("Accept", "application/json")
            if (config.token.isNotBlank()) {
                connection.setRequestProperty("Authorization", "Bearer ${config.token}")
            }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { it.readBounded() }.orEmpty()
            val elapsed = (System.nanoTime() - started) / 1_000_000

            if (code !in 200..299) {
                DebugLog.log("Home", "HTTP $code in $elapsed ms")
                return Result.Err("Home answered $code")
            }
            DebugLog.log("Home", "$method $path ok in $elapsed ms, ${response.length} B")
            Result.Ok(response)
        } catch (error: Exception) {
            val elapsed = (System.nanoTime() - started) / 1_000_000
            DebugLog.log("Home", "$method $path failed in $elapsed ms: ${error.javaClass.simpleName}")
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
        is SocketTimeoutException -> "Home timed out"
        is UnknownHostException -> "Can't find the home address"
        is ConnectException -> "Can't reach Home"
        else -> "Home request failed"
    }
}
