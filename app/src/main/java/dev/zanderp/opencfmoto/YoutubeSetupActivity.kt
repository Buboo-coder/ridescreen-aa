// SPDX-License-Identifier: AGPL-3.0-or-later
// Part of RideScreen AA (fork of OpenCfMoto). Free software under the GNU AGPL v3 or later.
package dev.zanderp.opencfmoto

import android.os.Bundle
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton

/**
 * Phone-side picker for the "watch a video on the dash" feature: paste a YouTube link here (no
 * search/browse on the dash itself — most dashes, the Zontes 368D included, have no touchscreen),
 * then play it. This sets [YtSession] and asks [AndroidAutoService] to soft-switch the live bike
 * link onto a YouTube Presentation the same way the map does (see [YtDashUi] / `VideoPipeline`).
 */
class YoutubeSetupActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_youtube_setup)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.yt_root)) { v, insets ->
            val b = insets.getInsets(SafeInsets.BARS)
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }

        val link = findViewById<EditText>(R.id.et_yt_link)
        val status = findViewById<TextView>(R.id.tv_yt_status)

        findViewById<MaterialButton>(R.id.btn_yt_play).setOnClickListener {
            val raw = link.text?.toString().orEmpty()
            val videoId = extractVideoId(raw)
            if (videoId == null) {
                Toast.makeText(this, R.string.youtube_setup_invalid_link, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            YtSession.prepare(videoId)
            val ok = AndroidAutoService.switchToYoutubeProjection(this)
            if (ok) {
                status.text = getString(R.string.youtube_setup_playing)
                status.visibility = android.view.View.VISIBLE
                LogBus.log("[YT] setup: playing $videoId on dash")
            } else {
                Toast.makeText(this, R.string.youtube_setup_connect_first, Toast.LENGTH_LONG).show()
                YtSession.clear()
            }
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
}
