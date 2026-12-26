// SPDX-License-Identifier: AGPL-3.0-or-later
// Part of RideScreen AA (fork of OpenCfMoto). Free software under the GNU AGPL v3 or later.
package dev.zanderp.opencfmoto

import android.annotation.SuppressLint
import android.net.ConnectivityManager
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton

/**
 * Standalone "watch a video" screen — entirely separate from the Android Auto / map video
 * pipeline (does not touch VideoPipeline, AndroidAutoService or EasyConnProber at all, by design:
 * this plays on the PHONE's own screen only, it is not mirrored to the bike dash). Paste a
 * YouTube link, it plays right here with a plain WebView + the YouTube IFrame API.
 *
 * Opened from its own home-screen tile; does not touch any other screen's code.
 *
 * While connected to the bike, the whole app process is pinned to the bike's Wi‑Fi so the video
 * stream to the dash stays stable — and that Wi‑Fi has no internet on purpose (see [BikeWifi] /
 * [AppHttp]). Without doing anything about it, this screen's WebView would inherit that same
 * no-internet pin and every video would fail to load. So while this screen is in the foreground
 * we temporarily re-pin the process to a real internet network (same helper the map feature
 * already uses), and put the bike pin back the moment we leave, so the dash connection is
 * unaffected afterward.
 */
class YoutubeSetupActivity : AppCompatActivity() {

    private var webView: WebView? = null
    private var pinnedForVideo = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_youtube_setup)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.yt_root)) { v, insets ->
            val b = insets.getInsets(SafeInsets.BARS)
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }

        val link = findViewById<EditText>(R.id.et_yt_link)
        val player = findViewById<FrameLayout>(R.id.yt_player_host)

        findViewById<MaterialButton>(R.id.btn_yt_play).setOnClickListener {
            val raw = link.text?.toString().orEmpty()
            val videoId = extractVideoId(raw)
            if (videoId == null) {
                Toast.makeText(this, R.string.youtube_setup_invalid_link, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            play(player, videoId)
        }
    }

    private fun play(host: FrameLayout, videoId: String) {
        try {
            webView?.let { host.removeView(it); it.destroy() }
            val wv = WebView(this)
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.mediaPlaybackRequiresUserGesture = false
            wv.settings.userAgentString = wv.settings.userAgentString
                ?.replace("; wv)", ")")
                ?: wv.settings.userAgentString
            wv.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                    // Let the embed iframe itself load normally.
                    if (url.contains("youtube.com/embed/")) {
                        return false
                    }
                    // Anything else (the "watch on YouTube" fallback button that YouTube's own
                    // error overlay shows, an "open the app" prompt, etc.) — hand it off to the
                    // real YouTube app or the phone's browser instead of silently doing nothing.
                    return try {
                        startActivity(
                            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)),
                        )
                        true
                    } catch (_: Exception) {
                        false
                    }
                }
            }
            wv.webChromeClient = WebChromeClient()
            host.removeAllViews()
            host.addView(wv, FrameLayout.LayoutParams(-1, -1))
            wv.loadDataWithBaseURL(
                "https://www.youtube.com",
                playerHtml(videoId),
                "text/html",
                "utf-8",
                null,
            )
            webView = wv
            LogBus.log("[YT] playing $videoId on phone screen")
        } catch (e: Exception) {
            Toast.makeText(this, "เล่นวิดีโอไม่สำเร็จ: $e", Toast.LENGTH_LONG).show()
            LogBus.log("[YT] play failed: $e")
        }
    }

    override fun onResume() {
        super.onResume()
        pinInternetForVideo()
    }

    override fun onPause() {
        unpinInternet()
        super.onPause()
    }

    override fun onDestroy() {
        unpinInternet()
        try { webView?.destroy() } catch (_: Exception) {}
        webView = null
        super.onDestroy()
    }

    /**
     * Re-points the WHOLE PROCESS's default network to a real internet connection (preferring
     * cellular — same as [AppHttp]'s map/nav calls) for as long as this screen is in front, so the
     * WebView can actually reach youtube.com even while the bike's no-internet Wi‑Fi is joined.
     * No-op (and harmless) when not currently pinned to the bike at all.
     */
    private fun pinInternetForVideo() {
        try {
            val cm = getSystemService(ConnectivityManager::class.java) ?: return
            AppHttp.ensureCellularUplink()
            val net = AppHttp.internetNetwork() ?: run {
                LogBus.log("[YT] no internet-capable network found yet to pin the video screen to")
                return
            }
            cm.bindProcessToNetwork(net)
            pinnedForVideo = true
            LogBus.log("[YT] pinned process to internet network for phone video playback")
        } catch (e: Exception) {
            LogBus.log("[YT] pin internet failed: $e")
        }
    }

    /** Restores whatever binding the rest of the app expects (bike Wi‑Fi if still connected). */
    private fun unpinInternet() {
        if (!pinnedForVideo) return
        pinnedForVideo = false
        try {
            if (BikeWifi.currentNetwork != null) {
                BikeWifi.rebindProcessToBike(this)
            } else {
                getSystemService(ConnectivityManager::class.java)?.bindProcessToNetwork(null)
            }
            LogBus.log("[YT] restored normal network binding after phone video playback")
        } catch (e: Exception) {
            LogBus.log("[YT] restore network bind failed: $e")
        }
    }

    /**
     * Pulls the 11-char video ID out of the common link shapes: youtu.be/ID, .../watch?v=ID
     * (including m.youtube.com), .../shorts/ID, .../embed/ID — with any extra query params
     * (&t=…, &list=…) left alone.
     */
    private fun extractVideoId(input: String): String? {
        val s = input.trim()
        val patterns = listOf(
            Regex("""youtu\.be/([A-Za-z0-9_-]{6,})"""),
            Regex("""[?&]v=([A-Za-z0-9_-]{6,})"""),
            Regex("""youtube\.com/shorts/([A-Za-z0-9_-]{6,})"""),
            Regex("""youtube\.com/embed/([A-Za-z0-9_-]{6,})"""),
        )
        for (p in patterns) {
            val m = p.find(s)
            if (m != null) return m.groupValues[1]
        }
        return null
    }

    /**
     * A minimal page holding just a single standard YouTube <iframe> embed — no custom
     * IFrame-API script injection. This is the well-known reliable way to play one video inside
     * an Android WebView; YouTube's own built-in controls (play/pause/seek/fullscreen) are used
     * directly since this is a touchscreen-phone feature, not the dash/knob use-case.
     */
    private fun playerHtml(videoId: String) = """
        <!DOCTYPE html>
        <html>
        <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=no">
            <style>html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden;}
            iframe{display:block;width:100%;height:100%;border:0;}</style>
        </head>
        <body>
            <iframe
                src="https://www.youtube.com/embed/$videoId?autoplay=1&playsinline=1&rel=0&modestbranding=1"
                allow="autoplay; encrypted-media; picture-in-picture"
                allowfullscreen></iframe>
        </body>
        </html>
    """.trimIndent()
}
