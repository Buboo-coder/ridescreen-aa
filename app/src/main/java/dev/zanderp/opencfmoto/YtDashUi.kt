// SPDX-License-Identifier: AGPL-3.0-or-later
// Part of RideScreen AA (fork of OpenCfMoto). Free software under the GNU AGPL v3 or later.
package dev.zanderp.opencfmoto

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import dev.zanderp.opencfmoto.aa.AaInput

/**
 * Dash-side UI for [YtSession]: one WebView playing the single video the rider picked on the
 * phone (no search/browse on the dash — most dashes, including the Zontes 368D, have no
 * touchscreen). Modeled on [GpxDashUi]'s bind()/release() contract but much simpler: no map
 * engine, no location — just a YouTube IFrame Player the pad's knob/OK can drive.
 *
 * Input (via [MapInputBridge], same sink [MediaButtonBridge] already prefers over Android Auto):
 *  - OK (ENTER)      → toggle play/pause
 *  - ▲/▼ (knob)      → seek -10s / +10s
 *  - ◀/▶ (DPAD L/R)  → seek -30s / +30s
 * Exit back to Android Auto / the map uses the app's existing "กลับไป Android Auto" button —
 * same as leaving the map Presentation — so this doesn't invent new BACK/HOME semantics.
 */
class YtDashUi(
    private val context: Context,
    private val root: FrameLayout,
    private val log: (String) -> Unit,
    private val isAlive: () -> Boolean,
) {
    private var webView: WebView? = null
    private var released = false

    @SuppressLint("SetJavaScriptEnabled")
    fun bind(): Boolean {
        val videoId = YtSession.videoId
        if (!YtSession.active || videoId.isBlank()) {
            log("[YT] bind: no video selected")
            return false
        }
        try {
            val wv = WebView(context)
            wv.setBackgroundColor(Color.BLACK)
            // This Presentation lives on a private VirtualDisplay (no MediaProjection) — hardware
            // video-surface compositing is unreliable there on some Android versions and can paint
            // black while audio still plays. Force software compositing for this WebView; costs some
            // CPU but is the safe default on a display that isn't the real screen.
            wv.setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.mediaPlaybackRequiresUserGesture = false
            wv.webViewClient = WebViewClient()
            wv.webChromeClient = WebChromeClient()
            root.addView(
                wv,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
            )
            wv.loadDataWithBaseURL(
                "https://www.youtube.com",
                playerHtml(videoId),
                "text/html",
                "utf-8",
                null,
            )
            webView = wv

            MapInputBridge.scrollSink = { delta ->
                if (!released && isAlive()) seek(if (delta < 0) -10 else 10)
            }
            MapInputBridge.keySink = { code ->
                if (!released && isAlive()) {
                    when (code) {
                        AaInput.KEY_ENTER -> togglePlay()
                        AaInput.KEY_LEFT -> seek(-30)
                        AaInput.KEY_RIGHT -> seek(30)
                        else -> log("[YT] unused key $code")
                    }
                }
            }
            log("[YT] player bound — video=$videoId")
            return true
        } catch (e: Exception) {
            log("[YT] bind failed: $e")
            return false
        }
    }

    private fun togglePlay() {
        webView?.evaluateJavascript("ocmToggle()", null)
    }

    private fun seek(deltaSec: Int) {
        webView?.evaluateJavascript("ocmSeek($deltaSec)", null)
    }

    fun release() {
        if (released) return
        released = true
        MapInputBridge.clear()
        try {
            webView?.let { wv ->
                root.removeView(wv)
                wv.loadUrl("about:blank")
                wv.destroy()
            }
        } catch (_: Exception) {
        }
        webView = null
        log("[YT] released")
    }

    private fun playerHtml(videoId: String) = """
        <!DOCTYPE html>
        <html>
        <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=no">
            <style>html,body,#player{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden;}</style>
        </head>
        <body>
            <div id="player"></div>
            <script>
                var tag = document.createElement('script');
                tag.src = "https://www.youtube.com/iframe_api";
                document.body.appendChild(tag);
                var player;
                function onYouTubeIframeAPIReady() {
                    player = new YT.Player('player', {
                        height: '100%', width: '100%', videoId: '$videoId',
                        playerVars: { autoplay: 1, controls: 0, playsinline: 1, rel: 0, fs: 0 },
                        events: { 'onReady': function(e){ e.target.playVideo(); } }
                    });
                }
                function ocmToggle() {
                    if (!player || !player.getPlayerState) return;
                    var s = player.getPlayerState();
                    if (s == 1) player.pauseVideo(); else player.playVideo();
                }
                function ocmSeek(d) {
                    if (!player || !player.getCurrentTime) return;
                    player.seekTo(Math.max(0, player.getCurrentTime() + d), true);
                }
            </script>
        </body>
        </html>
    """.trimIndent()
}
