package com.juanking16.micatalogotv

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.util.Log
import java.util.Locale

object DeviceDiagnostics {
    private const val TAG = "JuanPlayerDiag"

    private val targetTypes = listOf(
        "video/avc",
        "video/hevc",
        "video/x-vnd.on2.vp9",
        "video/av01",
        "audio/mp4a-latm",
        "audio/ac3",
        "audio/eac3",
        "audio/opus"
    )

    fun createReport(context: Context): String {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val runtime = Runtime.getRuntime()
        val codecs = runCatching { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.toList() }
            .getOrElse { emptyList() }

        val lines = mutableListOf<String>()
        lines += "JUANPLAYER · DIAGNÓSTICO 0.1"
        lines += "================================"
        lines += "Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL}"
        lines += "Marca/producto: ${Build.BRAND} / ${Build.PRODUCT}"
        lines += "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        lines += "Firmware: ${Build.DISPLAY}"
        lines += "ABI: ${Build.SUPPORTED_ABIS.joinToString()}"
        lines += String.format(Locale.US, "RAM total: %.0f MB", memory.totalMem / 1048576.0)
        lines += String.format(Locale.US, "RAM disponible: %.0f MB", memory.availMem / 1048576.0)
        lines += "Memoria baja: ${memory.lowMemory}"
        lines += String.format(Locale.US, "Heap app usado: %.0f MB", (runtime.totalMemory() - runtime.freeMemory()) / 1048576.0)
        lines += ""
        lines += "DECODIFICADORES DEL SISTEMA"
        lines += "================================"

        targetTypes.forEach { mime ->
            val matches = codecs.filter { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
            }
            lines += "$mime: ${matches.size} decoder(s)"
            matches.forEach { info ->
                val hardware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    if (info.isHardwareAccelerated) "HW" else "SW"
                } else {
                    "tipo no expuesto por Android"
                }
                val vendor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    if (info.isVendor) "vendor" else "platform"
                } else "n/a"
                lines += "  - ${info.name} [$hardware, $vendor]"
                runCatching {
                    val caps = info.getCapabilitiesForType(mime)
                    val video = caps.videoCapabilities
                    if (video != null) {
                        val max = video.supportedWidths.upper
                        val maxHeight = video.supportedHeights.upper
                        lines += "    max nominal: ${max}x${maxHeight}"
                        lines += "    1280x720@30: ${runCatching { video.areSizeAndRateSupported(1280, 720, 30.0) }.getOrDefault(false)}"
                    }
                }.onFailure { Log.w(TAG, "No se pudieron leer capacidades de ${info.name} para $mime", it) }
            }
        }

        val report = lines.joinToString("\n")
        Log.i(TAG, report)
        return report
    }
}
