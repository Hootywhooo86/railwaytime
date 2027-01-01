package app.railwaytime

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.pm.ServiceInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Message
import android.view.View
import android.webkit.WebChromeClient
import android.os.Looper
import android.os.SystemClock
import android.webkit.ClientCertRequest
import android.net.http.SslError
import android.webkit.HttpAuthHandler
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.railwaytime.core.AppSettings
import app.railwaytime.core.RailClock
import app.railwaytime.core.SignInCheck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** On duty = nothing talks to CN; the widget only shows the clocks. */
object Duty {
    fun isWorking(c: app.railwaytime.core.CatsInfo) = c.status?.contains("WORK", ignoreCase = true) == true

    /**
     * When CATS changes to WORKING, switch to on duty by itself (CN: no use while on duty).
     * Only on the change, so switching back to off duty yourself sticks. Switching off is up to
     * you: on duty nothing is fetched, so the app can't see you've finished.
     */
    fun checkWorking(context: Context) {
        val store = Store(context)
        val working = store.snapshot()?.cats?.let(::isWorking) == true
        if (working && !store.lastWorking && !store.onDuty) {
            store.log("CATS says WORKING — switched to on duty")
            set(context, true)
        }
        store.lastWorking = working
    }

    fun set(context: Context, onDuty: Boolean) {
        val store = Store(context)
        // Coming off duty = tied up: the 14 h / 18 h away-from-home clocks start here.
        if (store.onDuty && !onDuty) store.tieUpAt = System.currentTimeMillis()
        if (onDuty && !store.onDuty) Trips.onDuty(store)
        store.onDuty = onDuty
        if (onDuty) {
            RefreshScheduler.cancel(context)
            BoardAlerts.Reminder.cancelAll(context)
        } else {
            RefreshScheduler.refreshNow(context)
            RefreshScheduler.scheduleNext(context)
            BoardAlerts.Reminder.arm(context)
        }
        Widget.updateAll(context)
        LiveBoard.sync(context)
    }

    fun toggle(context: Context) = set(context, !Store(context).onDuty)
}

/**
 * Every [AppSettings.refreshMin] minutes while off duty. An exact alarm (the kind clock apps use)
 * wakes the phone on time even when it's asleep and starts the refresh as expedited work, which
 * also runs while the phone sleeps. A 15-minute WorkManager check re-arms the alarm if it's ever
 * lost and catches up when a refresh is overdue.
 */
object RefreshScheduler {
    const val ACTION_REFRESH = "app.railwaytime.REFRESH"
    const val ACTION_RENDER = "app.railwaytime.RENDER"
    const val KEY_MANUAL = "manual"
    private const val WORK = "refresh"
    private const val WATCHDOG = "refresh-watchdog"
    private const val BACKUP = "refresh-backup"
    private const val SIGNAL = "refresh-signal"
    private const val RETRY_MS = 2 * 60_000L

    private fun pending(context: Context, action: String, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT) = PendingIntent.getBroadcast(
        context, action.hashCode(),
        Intent(context, AlarmReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or flags,
    )

    private fun everyMs(context: Context) = Store(context).settings.refreshMin.coerceAtLeast(5) * 60_000L

    /** Ends a read that's running now; the next timed one stays armed. */
    fun stopNow(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
        WorkManager.getInstance(context).cancelUniqueWork(SIGNAL)
        context.stopService(Intent(context, RefreshService::class.java))
    }

    /** One read came up empty: look once more in two minutes instead of waiting the whole interval. */
    fun retrySoon(context: Context) = scheduleNext(context, RETRY_MS)

    /** No signal: nothing is tried until there's internet again, then the board is read right away. */
    fun whenOnline(context: Context) {
        val request = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
            .setInitialDelay(15, TimeUnit.SECONDS) // let the signal settle
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(SIGNAL, ExistingWorkPolicy.KEEP, request)
    }

    /** Arms the next refresh one interval from now. Called when a refresh alarm fires. */
    fun scheduleNext(context: Context, inMs: Long? = null) {
        val store = Store(context)
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(pending(context, ACTION_REFRESH))
        if (!store.onDuty) {
            val every = inMs ?: everyMs(context)
            val at = SystemClock.elapsedRealtime() + every
            val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending(context, ACTION_REFRESH))
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending(context, ACTION_REFRESH))
            }
            store.nextRefreshAt = System.currentTimeMillis() + every
            startWatchdog(context)
            startBackup(context, every)
        }
        scheduleClockSwitch(context)
    }

    /**
     * Makes sure a refresh is coming without pushing it back: opening the app or redrawing the
     * widget calls this, and it only arms an alarm when none is waiting.
     */
    fun ensure(context: Context) {
        val store = Store(context)
        if (store.onDuty) return
        val armed = pending(context, ACTION_REFRESH, PendingIntent.FLAG_NO_CREATE) != null &&
            store.nextRefreshAt > System.currentTimeMillis()
        if (!armed) scheduleNext(context)
        if (System.currentTimeMillis() - store.lastAttemptAt > everyMs(context) + 60_000) refreshNow(context)
        scheduleClockSwitch(context)
    }

    /** Redraw the widget clock when railtime changes offset (Nov 1), even on duty. */
    private fun scheduleClockSwitch(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        RailClock.nextSwitch(Store(context).settings, Instant.now())?.let {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, it.toEpochMilli() + 1_000, pending(context, ACTION_RENDER))
        }
    }

    /** If Android holds the alarm back, this catches it a minute and a half later (phone awake). */
    private fun startBackup(context: Context, every: Long) {
        val request = OneTimeWorkRequestBuilder<WatchdogWorker>().setInitialDelay(every + 90_000, TimeUnit.MILLISECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork(BACKUP, ExistingWorkPolicy.REPLACE, request)
    }

    private fun startWatchdog(context: Context) {
        val request = PeriodicWorkRequestBuilder<WatchdogWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WATCHDOG, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(pending(context, ACTION_REFRESH))
        Store(context).nextRefreshAt = 0
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
        WorkManager.getInstance(context).cancelUniqueWork(WATCHDOG)
        WorkManager.getInstance(context).cancelUniqueWork(BACKUP)
        WorkManager.getInstance(context).cancelUniqueWork(SIGNAL)
    }

    /** [manual]: you asked for it (widget or app), so it also runs while signed out. */
    fun refreshNow(context: Context, manual: Boolean = false) {
        if (Store(context).onDuty) return
        val request = OneTimeWorkRequestBuilder<RefreshWorker>()
            // Expedited: runs right away, even while the phone is asleep.
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(workDataOf(KEY_MANUAL to manual))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, if (manual) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
    }
}

/** Every 15 minutes: re-arms the refresh alarm if it was lost, and refreshes if one is overdue. */
class WatchdogWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        RefreshScheduler.ensure(applicationContext)
        BoardAlerts.checkStale(applicationContext)
        return Result.success()
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            RefreshScheduler.ACTION_REFRESH -> {
                RefreshService.start(context)
                RefreshScheduler.scheduleNext(context)
            }
            RefreshScheduler.ACTION_RENDER -> RefreshScheduler.ensure(context)
            // Boot / app update / exact-alarm permission changed: alarms are gone, set them again.
            else -> {
                NapAlarm.restore(context)
                BoardAlerts.Reminder.arm(context)
                RefreshScheduler.refreshNow(context)
                RefreshScheduler.scheduleNext(context)
            }
        }
        Widget.updateAll(context)
    }
}

/** One refresh: load the board and save it, or record why not. Shared by the service and the worker. */
object Refresher {
    private const val SIGNED_OUT_RETRY_MS = 30 * 60_000L
    private const val BLOCKED_RETRY_MS = 3 * 60 * 60_000L

    /** One read at a time: the timer and a tap could otherwise both be loading CN's page. */
    private val busy = kotlinx.coroutines.sync.Mutex()

    suspend fun run(context: Context, manual: Boolean, via: String) {
        if (manual) busy.lock() else if (!busy.tryLock()) return
        try {
            read(context, manual, via)
        } finally {
            busy.unlock()
        }
    }

    private suspend fun read(context: Context, manual: Boolean, via: String) {
        val store = Store(context)
        if (store.onDuty) return
        // You're on the CN page yourself: stay out of the way of your sign-in.
        if (IvrmActivity.open && !manual) return
        if (!manual && !online(context)) {
            store.log("refresh ($via): no signal, waiting for it")
            store.lastAttemptAt = System.currentTimeMillis()
            store.setStatusOffline()
            RefreshScheduler.whenOnline(context)
            Widget.updateAll(context)
            return
        }
        // Signed out: only look again every half hour (or when you tap refresh) until you sign in.
        val signedOutRecently = store.status == Store.Status.SIGN_IN &&
            System.currentTimeMillis() - store.statusAt < SIGNED_OUT_RETRY_MS
        if (signedOutRecently && !manual) {
            store.log("refresh skipped ($via): signed out, retrying every 30 min")
            return
        }
        // Blocked by CN: don't keep knocking (repeated refusals show up in their logs). Look again
        // every 3 hours, or when you tap refresh.
        val blockedRecently = store.status == Store.Status.BLOCKED &&
            System.currentTimeMillis() - store.statusAt < BLOCKED_RETRY_MS
        if (blockedRecently && !manual) {
            store.log("refresh skipped ($via): IVRM blocking the app, retrying every 3 h")
            return
        }
        store.lastAttemptAt = System.currentTimeMillis()
        store.refreshing = true
        Widget.updateAll(context)
        store.log("refresh ($via): ${CnWeb.safeUrl(store.boardUrl ?: store.settings.sharepointUrl)}")
        try {
            val r = IvrmFetcher.fetch(context, store.boardUrl, store.settings, manual)
            val read = when (r) {
                is IvrmFetcher.Result.Board -> null
                IvrmFetcher.Result.SignIn -> SignInCheck.Read.SIGN_IN_PAGE
                IvrmFetcher.Result.Blocked -> SignInCheck.Read.REFUSED
                is IvrmFetcher.Result.Failed -> SignInCheck.Read.NO_BOARD
            }
            val online = online(context)
            if (read != null && online && !manual) store.misses++
            val verdict = read?.let { SignInCheck.verdict(it, online, store.misses) } ?: SignInCheck.Verdict.WAIT
            when (r) {
                is IvrmFetcher.Result.Board -> {
                    BoardAlerts.save(context, r.text, r.url)
                    store.log("refresh: board updated")
                }
                IvrmFetcher.Result.SignIn -> {
                    store.setStatus(Store.Status.SIGN_IN)
                    store.log("refresh: IVRM visit expired or signed out — tap ⟳ (or update from Chrome)")
                }
                is IvrmFetcher.Result.Failed -> {
                    if (verdict == SignInCheck.Verdict.PROBABLY_EXPIRED) store.setStatus(Store.Status.SIGN_IN)
                    else store.setStatus(Store.Status.ERROR, if (online) r.reason else "No internet connection")
                    store.log("refresh failed: ${r.reason}")
                    if (!manual && online && store.misses == 1) RefreshScheduler.retrySoon(context)
                }
                IvrmFetcher.Result.Blocked -> {
                    store.setStatus(Store.Status.BLOCKED, "CN refused the page (HTTP 403). Tap RESET CN SIGN-IN. If CN still refuses, use UPDATE FROM CHROME.")
                    store.log("refresh: IVRM answered 403 (blocked) — pausing automatic refresh")
                }
            }
            if (verdict != SignInCheck.Verdict.WAIT) BoardAlerts.signInNeeded(context, verdict, asked = manual)
        } finally {
            store.refreshing = false
            Widget.updateAll(context)
        }
    }

    private fun online(context: Context): Boolean {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    const val CHANNEL = "refresh"
    const val NOTIFICATION_ID = 10

    /** The quiet notification Android requires while a refresh runs in the foreground. */
    fun notification(context: Context): Notification {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Board refresh", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Shown for a few seconds while the crew board refreshes"
                setShowBadge(false)
            },
        )
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_refresh)
            .setContentTitle("Checking the crew board…")
            .setOngoing(true)
            .build()
    }
}

/**
 * The timed refresh runs as a short foreground service: with the phone asleep, Android cuts
 * background apps off the network and stalls hidden web pages, but a foreground service gets
 * both. The exact alarm is what allows it to start from the background. It stops itself when done.
 */
class RefreshService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Refresher.notification(this)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(Refresher.NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(Refresher.NOTIFICATION_ID, n)
        }
        if (job?.isActive != true) {
            job = scope.launch {
                try {
                    Refresher.run(this@RefreshService, manual = false, via = "timer")
                } finally {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            if (Store(context).onDuty) return
            runCatching { context.startForegroundService(Intent(context, RefreshService::class.java)) }
                .onFailure {
                    // Not allowed right now (e.g. no exact-alarm permission): queue it instead.
                    Store(context).log("refresh: foreground start refused (${it.javaClass.simpleName}); queued instead")
                    RefreshScheduler.refreshNow(context)
                }
        }
    }
}

/** Taps on ⟳ / Refresh now, the watchdog and boot catch-up run here. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val manual = inputData.getBoolean(RefreshScheduler.KEY_MANUAL, false)
        Refresher.run(applicationContext, manual, via = if (manual) "tapped" else "catch-up")
        return Result.success()
    }

    /** Only used before Android 12, where expedited work runs as a short foreground job. */
    override suspend fun getForegroundInfo(): ForegroundInfo =
        ForegroundInfo(Refresher.NOTIFICATION_ID, Refresher.notification(applicationContext))
}

/**
 * Loads IVRM in an off-screen WebView with the cookies from your own sign-in
 * (see [IvrmActivity]) and reads the page. Nothing is sent anywhere else.
 */
object IvrmFetcher {
    sealed interface Result {
        data class Board(val text: String, val url: String?) : Result
        data object SignIn : Result

        /** IVRM answered 403 Forbidden: CN's security won't let this browser in. */
        data object Blocked : Result
        data class Failed(val reason: String) : Result
    }

    private val SIGN_IN_HOSTS = listOf("login.microsoftonline.com", "login.microsoft.com", "login.live.com", "adfs", "sts.", "okta")

    fun isSignInUrl(url: String?): Boolean = url != null && SIGN_IN_HOSTS.any { url.contains(it, ignoreCase = true) }

    /** Decodes evaluateJavascript's JSON string result. */
    fun decodeJs(json: String?): String = runCatching { JSONTokener(json).nextValue() as? String }.getOrNull() ?: ""

    /** How long a sign-in page may stay up before we decide you're signed out (SSO passes through faster). */
    private const val SIGN_IN_SETTLE_MS = 8_000L

    /**
     * 1. The saved IVRM page (fast, but IVRM's visit can expire).
     * 2. Otherwise the way you'd do it: SharePoint → Mobile Crew → read the board.
     */
    /**
     * Timed refreshes only read the IVRM page itself (one page, nothing else). Going through
     * SharePoint → Mobile Crew to start a fresh IVRM visit happens only when you tap refresh.
     */
    suspend fun fetch(context: Context, boardUrl: String?, settings: AppSettings, manual: Boolean): Result {
        val store = Store(context)
        if (boardUrl != null) {
            // Long enough for a weak signal; when the saved IVRM visit has expired the page just hangs.
            val direct = browse(context, boardUrl, followMobileCrew = false, timeoutMs = 30_000)
            if (direct !is Result.Failed && direct != Result.Blocked) return direct
            if (direct == Result.Blocked && !manual) return direct // refused: say so, and leave CN alone for a while
            val why = if (direct is Result.Failed) direct.reason else "IVRM answered 403"
            if (!manual) {
                store.log("refresh: IVRM page didn't show the board ($why)")
                return Result.Failed(why)
            }
            store.log("refresh: saved IVRM page didn't show the board ($why); going via SharePoint")
        }
        return browse(context, settings.sharepointUrl, followMobileCrew = true, timeoutMs = 75_000)
    }

    /** Loads [startUrl] in hidden WebViews (new windows included) until a page shows the board. */
    private suspend fun browse(context: Context, startUrl: String, followMobileCrew: Boolean, timeoutMs: Long): Result =
        withContext(Dispatchers.Main) {
            val main = Handler(Looper.getMainLooper())
            val views = mutableListOf<WebView>()
            val loads = HashMap<WebView, Int>()
            val followedFrames = mutableSetOf<String>()
            var followedCrew = false
            var lastUrl: String? = null
            var lastError: String? = null
            var lastText = ""
            var ivrmForbidden = false
            try {
                val result = withTimeoutOrNull(timeoutMs) {
                    suspendCancellableCoroutine { cont ->
                        lateinit var newView: () -> WebView

                        // Look for SharePoint's Mobile Crew link for up to 20 s while the page draws.
                        fun openMobileCrew(view: WebView, triesLeft: Int = 40) {
                            if (followedCrew || !cont.isActive || triesLeft == 0) return
                            view.evaluateJavascript(CnWeb.MOBILE_CREW_JS) { json ->
                                val found = runCatching { JSONObject(decodeJs(json)) }.getOrNull()
                                when {
                                    found?.has("href") == true -> {
                                        followedCrew = true
                                        Store(context).log("refresh: opening Mobile Crew")
                                        view.loadUrl(found.getString("href"))
                                    }
                                    found?.has("clicked") == true -> {
                                        followedCrew = true
                                        Store(context).log("refresh: clicked Mobile Crew")
                                    }
                                    else -> main.postDelayed({ openMobileCrew(view, triesLeft - 1) }, 500)
                                }
                            }
                        }

                        val chrome = object : WebChromeClient() {
                            // Mobile Crew opens a new window: give it its own hidden page.
                            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                                (resultMsg.obj as WebView.WebViewTransport).webView = newView()
                                resultMsg.sendToTarget()
                                return true
                            }
                        }
                        val client = object : WebViewClient() {
                            override fun onPageStarted(view: WebView, pageUrl: String?, favicon: android.graphics.Bitmap?) {
                                lastUrl = pageUrl
                                loads[view] = (loads[view] ?: 0) + 1
                            }

                            override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String) {
                                handler.cancel()
                                if (cont.isActive) cont.resume(Result.SignIn)
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                if (!request.isForMainFrame) return
                                lastError = "${request.url.host}: ${error.description}"
                                // Saved IVRM address failing: don't wait, go via SharePoint.
                                if (!followMobileCrew && cont.isActive) cont.resume(Result.Failed(lastError!!))
                            }

                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                                if (!request.isForMainFrame || response.statusCode < 400) return
                                lastError = "${request.url.host} answered HTTP ${response.statusCode}"
                                // IVRM itself saying 403 Forbidden: stop here, it won't let this browser in.
                                if (response.statusCode == 403 && request.url.host?.contains("ivrm", ignoreCase = true) == true) {
                                    ivrmForbidden = true
                                    if (cont.isActive) cont.resume(Result.Blocked)
                                    return
                                }
                                if (!followMobileCrew && cont.isActive) cont.resume(Result.Failed(lastError!!))
                            }

                            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                                if (!CnTls.handle(context, error, handler) { Store(context).log("refresh: $it") }) {
                                    lastError = "certificate problem on ${CnWeb.safeUrl(error.url)} (${error.primaryError})"
                                }
                            }

                            override fun onReceivedClientCertRequest(view: WebView, request: ClientCertRequest) {
                                CnWeb.answerClientCert(context, request, activity = null)
                            }

                            override fun onPageFinished(view: WebView, pageUrl: String?) {
                                lastUrl = pageUrl
                                val mine = (loads[view] ?: 0) + 1
                                loads[view] = mine
                                if (isSignInUrl(pageUrl)) {
                                    // Signed in, Microsoft's page just passes us on. Only if it's still
                                    // sitting there a few seconds later are you really signed out.
                                    main.postDelayed({
                                        if (loads[view] == mine && cont.isActive) cont.resume(Result.SignIn)
                                    }, SIGN_IN_SETTLE_MS)
                                    return
                                }
                                val onSharePoint = followMobileCrew && !followedCrew
                                CnWeb.readBoard(
                                    view,
                                    stillWanted = { loads[view] == mine && cont.isActive },
                                    done = { text ->
                                        if (text != null) {
                                            cont.resume(Result.Board(text, view.url))
                                            return@readBoard
                                        }
                                        // Board embedded from another site: open it directly.
                                        view.evaluateJavascript(CnWeb.CREW_FRAMES_JS) { frames ->
                                            CnWeb.crewFrames(frames).firstOrNull { followedFrames.add(it) }?.let(view::loadUrl)
                                        }
                                        if (onSharePoint) openMobileCrew(view)
                                    },
                                    forMs = if (onSharePoint) 1_500 else 8_000,
                                    onText = { lastText = it },
                                )
                            }
                        }
                        newView = {
                            WebView(context.applicationContext).also { w ->
                                CnWeb.configure(w)
                                // The widget doesn't need pictures.
                                w.settings.loadsImagesAutomatically = false
                                w.settings.blockNetworkImage = true
                                w.settings.javaScriptCanOpenWindowsAutomatically = true
                                w.settings.setSupportMultipleWindows(true)
                                // A phone-sized page: SharePoint only draws what's "on screen", and a
                                // hidden WebView is otherwise 0×0.
                                w.measure(
                                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                                    View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY),
                                )
                                w.layout(0, 0, 1080, 2340)
                                w.webChromeClient = chrome
                                w.webViewClient = client
                                views += w
                            }
                        }
                        newView().loadUrl(startUrl)
                    }
                }
                result ?: when {
                    ivrmForbidden -> Result.Blocked
                    isSignInUrl(lastUrl) -> Result.SignIn
                    else -> Result.Failed(
                        lastError ?: buildString {
                            append(if (followMobileCrew && !followedCrew) "Mobile Crew link not found" else "no board")
                            append(" at ${CnWeb.safeUrl(lastUrl)}")
                            val snippet = lastText.replace(Regex("""\s+"""), " ").trim().take(120)
                            if (snippet.isNotEmpty()) append(" — page said: \"$snippet\"")
                        },
                    )
                }
            } finally {
                views.forEach(CnWeb::close)
            }
        }
}
