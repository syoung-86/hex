package anomaly.hex.android.opencode

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo
import anomaly.hex.android.DebugLog
import anomaly.hex.android.accessibility.Inserter
import anomaly.hex.android.commands.CommandRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One ask: fetch an answer from OpenCode, run the actions it asked for, and
 * place the text. It is shared by the bubble's ask chip and the Hex Ask
 * screen, so both do exactly the same thing.
 *
 * Actions are the same bounded set [CommandRunner] already performs for the
 * local grammar; the reply cannot reach anything the phone would not do by
 * voice on its own.
 */
object OpenCodeAsk {
    data class Outcome(
        val ok: Boolean,
        val message: String,
        val text: String,
        val inserted: Boolean,
        val before: Inserter.Before?,
        val copied: Boolean,
    )

    suspend fun run(
        context: Context,
        text: String,
        app: String?,
        target: AccessibilityNodeInfo?,
    ): Outcome {
        val result = withContext(Dispatchers.IO) {
            OpenCodeClient.ask(context.applicationContext, text, app)
        }

        if (result is OpenCodeClient.Result.Err) {
            return Outcome(
                ok = false,
                message = result.message,
                text = "",
                inserted = false,
                before = null,
                copied = false,
            )
        }

        val reply = (result as OpenCodeClient.Result.Ok).reply
        val actions = reply.actions.map { CommandRunner.run(context, it) }
        val actionsOk = actions.all { it.ok }
        val actionMessage = actions.map { it.message }
            .filter { it.isNotBlank() }
            .joinToString("; ")

        var inserted = false
        var copied = false
        var before: Inserter.Before? = null

        if (reply.text.isNotBlank()) {
            if (reply.insert && target != null) {
                when (val placed = Inserter.insert(context, target, reply.text)) {
                    is Inserter.Outcome.Inserted -> {
                        inserted = true
                        before = placed.before
                    }

                    Inserter.Outcome.Pasted -> inserted = true
                    Inserter.Outcome.Copied -> copied = true
                    is Inserter.Outcome.Failed -> copied = copy(context, reply.text)
                }
            } else {
                copied = copy(context, reply.text)
            }
        }

        val message = listOf(actionMessage, reply.text)
            .filter { it.isNotBlank() }
            .joinToString(" — ")
            .ifBlank { if (actionsOk) "Done" else "Nothing to do" }

        DebugLog.log(
            "Ask",
            "${reply.actions.size} actions, ${reply.text.length} chars, " +
                "insert=$inserted copy=$copied",
        )

        return Outcome(
            ok = (reply.actions.isNotEmpty() && actionsOk) || reply.text.isNotBlank(),
            message = message,
            text = reply.text,
            inserted = inserted,
            before = before,
            copied = copied,
        )
    }

    private fun copy(context: Context, text: String): Boolean = try {
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("Hex", text))
        true
    } catch (error: Exception) {
        DebugLog.log("Ask", "copy failed: ${error.javaClass.simpleName}")
        false
    }
}
