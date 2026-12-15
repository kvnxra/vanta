package org.openstream.player.data.resolver

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.view.Display

object VideoCodecSupport {

    fun hasHardwareAv1(minHeight: Int = 1080): Boolean {
        return runCatching {
            val codecs = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
            codecs.any { info ->
                !info.isEncoder &&
                    isHardwareCodec(info) &&
                    info.supportedTypes.any { type ->
                        if (!type.equals("video/av01", ignoreCase = true)) return@any false
                        val caps = runCatching { info.getCapabilitiesForType(type) }.getOrNull()
                        val videoCaps = caps?.videoCapabilities ?: return@any true
                        videoCaps.supportedHeights.contains(minHeight) ||
                            videoCaps.supportedHeights.upper >= minHeight
                    }
            }
        }.getOrDefault(false)
    }

    fun hasHardwareHevc(): Boolean {
        return runCatching {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any { info ->
                !info.isEncoder &&
                    isHardwareCodec(info) &&
                    info.supportedTypes.any { it.equals("video/hevc", ignoreCase = true) }
            }
        }.getOrDefault(true)
    }

    fun hasHardwareDolbyVision(): Boolean {
        return runCatching {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any { info ->
                !info.isEncoder &&
                    isHardwareCodec(info) &&
                    info.supportedTypes.any { it.equals("video/dolby-vision", ignoreCase = true) }
            }
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    fun displaySupportsDolbyVision(display: Display?): Boolean {
        display ?: return false
        return runCatching {
            val hdrTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                display.mode.supportedHdrTypes
            } else {
                display.hdrCapabilities?.supportedHdrTypes ?: intArrayOf()
            }
            hdrTypes.contains(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION)
        }.getOrDefault(false)
    }

    fun qualityLabelHeight(label: String?): Int {
        val norm = label?.trim()?.lowercase().orEmpty()
        return when {
            norm.contains("2160") || norm == "4k" -> 2160
            norm.contains("1440") || norm == "2k" || norm == "qhd" -> 1440
            norm.contains("1080") || norm == "fullhd" || norm == "fhd" -> 1080
            norm.contains("720") || norm == "high" || norm == "hd" -> 720
            norm.contains("480") || norm == "medium" || norm == "sd" -> 480
            norm.contains("360") || norm == "low" -> 360
            else -> Regex("(\\d{3,4})p").find(norm)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        }
    }

    private fun isHardwareCodec(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (info.isSoftwareOnly) return false
            if (info.isHardwareAccelerated) return true
        }
        val name = info.name.lowercase()
        return !name.startsWith("omx.google.") &&
            !name.startsWith("c2.android.") &&
            !name.contains("sw") &&
            !name.contains("ffmpeg")
    }
}
