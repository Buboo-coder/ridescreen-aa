// SPDX-License-Identifier: AGPL-3.0-or-later
// Part of RideScreen AA (fork of OpenCfMoto). Free software under the GNU AGPL v3 or later.
package dev.zanderp.opencfmoto

/**
 * Process-global state for the "watch a video" → bike path (own-content [VideoPipeline], same
 * Presentation/VirtualDisplay mechanism [GpxSession] uses for the map — not Android Auto, not
 * MediaProjection). The rider picks a YouTube link on the phone first ([YoutubeSetupActivity]);
 * the dash then shows just that one video (no browsing/search on the dash itself, since most
 * dashes have no touchscreen).
 */
object YtSession {
    @Volatile var active: Boolean = false
        private set

    @Volatile var videoId: String = ""
        private set

    @Volatile var title: String = ""
        private set

    fun prepare(videoId: String, title: String = "") {
        this.videoId = videoId
        this.title = title
        active = true
    }

    fun clear() {
        active = false
        videoId = ""
        title = ""
    }
}
