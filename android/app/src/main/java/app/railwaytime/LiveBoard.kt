package app.railwaytime

import android.content.Context
import android.util.Base64
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.railwaytime.core.AiBrief
import app.railwaytime.core.DayTime
import app.railwaytime.core.Predictor
import app.railwaytime.core.RailClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * The live AI connection (off unless you turn it on). Each new board is sent to your own 128bit
 * server, and an AI you give the link to (Muse, Claude…) can read it there. What's sent is
 * [AiBrief]: positions, statuses, times and trains — no names or initials. Nothing here talks to
 * CN. Turning it off wipes the board from the server and kills the link.
 */
object LiveBoard {
    private const val SERVER = "https://wvflpwtaszpstmjpkrhu.supabase.co/functions/v1/crew-board"
    private const val WORK = "live-board"

    class Refused(val code: Int, message: String) : Exception(message)

    private fun newKey(): String {
        val b = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun link(store: Store): String? = store.liveReadKey?.takeIf { store.liveOn }?.let { "$SERVER/mcp/$it" }

    /** Ready to paste into Muse, which builds its connector from a chat message. */
    fun museMessage(store: Store): String? = link(store)?.let {
        "Open this web page and read it. It's my live crew board: plain text, read-only, no sign-in needed.\n\n$it\n\n" +
            "Tell me which train I'm likely to get and when I'd be called. Then save this as a skill called \"My Crew Board\": " +
            "every time I ask what I'll be working or when I'll be called, open that same link again first, because the page changes every few minutes. " +
            "Keep the link private.\n\n" +
            "(If you'd rather build a connector, the same link is also a remote MCP server over streamable HTTP with no authentication. Its one tool is get_my_crew_board.)"
    }

    /** Registers this phone with a pairing code. Call off the main thread. */
    fun pair(store: Store, code: String) {
        val key = store.livePhoneKey ?: newKey()
        call("POST", "pair", key, JSONObject().put("code", code.trim()))
        store.livePhoneKey = key
    }

    fun turnOn(context: Context) {
        val store = Store(context)
        store.liveReadKey = newKey()
        store.liveReadAt = 0
        store.liveOn = true
        store.liveStatus = "Connecting…"
        sync(context)
    }

    fun turnOff(context: Context) {
        val store = Store(context)
        store.liveOn = false
        store.liveReadKey = null
        store.liveStatus = "Turning off…"
        sync(context)
    }

    /** Makes the server match the phone: sends the latest board, or wipes it when off. */
    fun sync(context: Context) {
        val store = Store(context)
        if (store.livePhoneKey == null) return
        if (!store.liveOn && store.liveStatus == null) return // off, and the server knows
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<LiveBoardWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build(),
        )
    }

    /** What the AI gets to read. On duty: only that you're working. */
    fun brief(context: Context): String {
        val store = Store(context)
        val settings = store.settings
        val now = RailClock.boardNow(settings, Instant.now())
        if (store.onDuty) return "The user is on duty (railtime right now: ${DayTime.format(now)}). The board isn't read while they work, so there's nothing to predict until they tie up."
        val snapshot = store.snapshot()?.takeIf { it.isUsable }
            ?: return "No board on the phone yet (railtime right now: ${DayTime.format(now)}). The user needs to refresh the app."
        val lead = settings.callLeadMin.toLong()
        val away = Summary.build(context).awayLong?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        val read = store.fetchedAt.takeIf { it > 0 }?.let { RailClock.boardNow(settings, Instant.ofEpochMilli(it)) }
        return AiBrief.build(snapshot, Predictor.predict(snapshot, now, lead), now, lead, away, live = true, boardReadAt = read)
    }

    /** One at a time, so a send that's under way can't land after the switch-off that follows it. */
    @Synchronized
    fun send(context: Context) {
        val store = Store(context)
        val key = store.livePhoneKey ?: return
        val read = store.liveReadKey
        if (store.liveOn && read != null) {
            val reply = call("PUT", "board", key, JSONObject().put("read_key", read).put("brief", brief(context).take(20_000)))
            // When an AI last opened the link, so you can see whether yours really is connected.
            store.liveReadAt = runCatching { Instant.parse(reply.getString("last_read")).toEpochMilli() }.getOrDefault(0)
        } else {
            call("DELETE", "board", key, null)
        }
    }

    private fun call(method: String, path: String, key: String, body: JSONObject?): JSONObject {
        val c = URL("$SERVER/$path").openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("Authorization", "Bearer $key")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = c.responseCode
            if (code !in 200..299) {
                val why = runCatching { JSONObject(c.errorStream.bufferedReader().readText()).getString("error") }.getOrNull()
                throw Refused(code, why ?: "server said $code")
            }
            return JSONObject(c.inputStream.bufferedReader().readText())
        } finally {
            c.disconnect()
        }
    }
}

class LiveBoardWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val store = Store(applicationContext)
        val on = store.liveOn
        try {
            LiveBoard.send(applicationContext)
            if (store.liveOn == on) {
                val at = DayTime.clock(RailClock.railNow(store.settings, Instant.now()))
                store.liveStatus = if (on) "Live · last sent $at railtime" else null
            }
            Result.success()
        } catch (e: LiveBoard.Refused) {
            store.log("live connection: ${e.code} ${e.message}")
            store.liveStatus = "Not sent: ${e.message}"
            if (e.code >= 500 && runAttemptCount < 6) Result.retry() else Result.failure()
        } catch (e: java.io.IOException) {
            store.liveStatus = if (on) "Not sent yet: no connection. Will try again" else "Turning off… waiting for a connection"
            // Keep trying to switch off for as long as it takes; a missed board is replaced by the next one.
            if (!on || runAttemptCount < 6) Result.retry() else Result.failure()
        }
    }
}
