package app.railwaytime

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.security.KeyChain
import android.webkit.ClientCertRequest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import app.railwaytime.core.PageText
import org.json.JSONArray

/** WebView setup shared by the sign-in screen and background refresh. */
object CnWeb {
    /** Finds embedded IVRM / crew pages (SharePoint can show them in an iframe we can't read across sites). */
    const val CREW_FRAMES_JS = """
(function(){
  return Array.prototype.map.call(document.querySelectorAll('iframe'), function(f){ return f.src || ''; })
    .filter(function(s){ return /ivrm|crew/i.test(s); });
})()
"""

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(web: WebView) {
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.loadWithOverviewMode = true
        web.settings.useWideViewPort = true
        // Read only: pages are shown and read, never kept as files. The user agent stays Android's
        // own, so CN sees this for what it is: an app's built-in browser.
        web.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        web.settings.allowFileAccess = false
        web.setDownloadListener { url, _, _, _, _ -> Store(web.context).log("file not downloaded: ${safeUrl(url)}") }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
    }

    /** Everything the app's browser remembers about your sign-in. Your board and settings stay. */
    fun forgetSignIn(context: Context, done: () -> Unit) {
        android.webkit.WebStorage.getInstance().deleteAllData()
        android.webkit.WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
        WebView.clearClientCertPreferences(null)
        CookieManager.getInstance().removeAllCookies {
            CookieManager.getInstance().flush()
            done()
        }
    }

    /** Closes a page and clears anything the browser cached from it. Your sign-in stays. */
    fun close(web: WebView) {
        web.stopLoading()
        web.clearCache(true)
        web.destroy()
    }

    /**
     * Reads the page every [everyMs] until it shows a crew board, then calls [done] with the text;
     * after [forMs] without one, calls [done] with null. Stops quietly once [stillWanted] is false.
     */
    fun readBoard(
        view: WebView,
        stillWanted: () -> Boolean,
        done: (String?) -> Unit,
        everyMs: Long = 300,
        forMs: Long = 6_000,
        onText: (String) -> Unit = {},
    ) {
        val settle = app.railwaytime.core.BoardSettle()
        val until = SystemClock.uptimeMillis() + forMs
        // Not view.postDelayed: a WebView that isn't on screen (background refresh) never runs those.
        val main = Handler(Looper.getMainLooper())
        fun attempt() {
            if (!stillWanted()) return
            view.evaluateJavascript(PageText.EXTRACT_JS) { json ->
                if (!stillWanted()) return@evaluateJavascript
                val text = IvrmFetcher.decodeJs(json)
                onText(text)
                when {
                    settle.ready(text, SystemClock.uptimeMillis()) -> done(text)
                    !settle.waiting && SystemClock.uptimeMillis() >= until -> done(null)
                    else -> main.postDelayed(::attempt, everyMs)
                }
            }
        }
        attempt()
    }

    /** Scheme, host and path only: no query strings (they can carry sign-in tokens). */
    fun safeUrl(url: String?): String = url?.let {
        runCatching { Uri.parse(it).let { u -> "${u.scheme}://${u.host}${u.path.orEmpty()}" } }.getOrNull()
    } ?: "?"

    /**
     * A site asked for a device certificate (company phones often have one from Intune).
     * Chrome offers it automatically; WebView refuses unless we answer. With [activity] you get
     * Android's certificate picker; the choice is remembered for background refreshes.
     */
    fun answerClientCert(context: Context, request: ClientCertRequest, activity: Activity?) {
        val store = Store(context)
        store.log("certificate requested by ${request.host}")
        fun proceedWith(alias: String) = Thread {
            val key = runCatching { KeyChain.getPrivateKey(context, alias) }.getOrNull()
            val chain = runCatching { KeyChain.getCertificateChain(context, alias) }.getOrNull()
            if (key != null && chain != null) request.proceed(key, chain) else {
                store.log("certificate $alias not usable")
                request.cancel()
            }
        }.start()
        val saved = store.certAlias
        when {
            activity != null -> KeyChain.choosePrivateKeyAlias(
                activity, { alias ->
                    if (alias == null) {
                        store.log("no certificate chosen")
                        request.cancel()
                    } else {
                        store.certAlias = alias
                        proceedWith(alias)
                    }
                },
                request.keyTypes, request.principals, request.host, request.port, saved,
            )
            saved != null -> proceedWith(saved)
            else -> request.cancel()
        }
    }

    /**
     * Finds SharePoint's link to IVRM. A link that goes to ivrm.cn.ca wins outright. Otherwise an
     * element reading "Mobile Crew" — but never one that links somewhere else (SharePoint also has
     * a "Mobile Crew" entry going to the SAP portal, portal.cn.ca, which answers Bad Gateway).
     * Returns {"href": …}, {"clicked": true} when it had to be clicked, or {} if not drawn yet.
     */
    const val MOBILE_CREW_JS = """
(function(){
  var as=document.querySelectorAll('a[href]');
  for(var i=0;i<as.length;i++){ if(/ivrm\.cn\.ca/i.test(as[i].href)) return JSON.stringify({href:as[i].href}); }
  var re=/mobile\s*crew/i;
  var els=document.querySelectorAll('a,button,[role=link],[role=button],[aria-label],[title]');
  for(var j=0;j<els.length;j++){
    var e=els[j];
    var t=(e.getAttribute('aria-label')||'')+' '+(e.getAttribute('title')||'')+' '+(e.textContent||'');
    if(!re.test(t))continue;
    var a=e.closest('a');
    if(a&&a.href&&/^https?:/.test(a.href)){
      if(!/ivrm/i.test(a.href))continue;
      return JSON.stringify({href:a.href});
    }
    e.click();
    return JSON.stringify({clicked:true});
  }
  return '{}';
})()
"""

    fun isWebUrl(url: String?): Boolean = url != null && (url.startsWith("https://") || url.startsWith("http://"))

    /** Parses the [CREW_FRAMES_JS] result. */
    fun crewFrames(json: String?): List<String> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).map { a.getString(it) }.filter(::isWebUrl)
    }.getOrDefault(emptyList())
}
