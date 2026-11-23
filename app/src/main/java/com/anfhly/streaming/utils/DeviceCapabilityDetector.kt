package com.anfhly.streaming.utils

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import kotlin.math.max

/**
 * Detecta las capacidades reales del dispositivo para reproducción de video.
 * 
 * Muchos dispositivos Android TV dicen soportar 4K pero realmente solo funcionan
 * bien hasta 1080p debido a limitaciones de RAM, procesador o decodificador de hardware.
 */
object DeviceCapabilityDetector {

    private const val TAG = "DeviceCapability"
    
    data class DeviceCapabilities(
        val maxRecommendedHeight: Int,
        val maxRecommendedBitrate: Long,
        val hardwareDecoderAvailable: Boolean,
        val totalRamMB: Long,
        val displayHeightPixels: Int,
        val chipset: String,
        val reason: String
    )

    /**
     * Detecta las capacidades reales del dispositivo.
     * 
     * @param context Contexto de la aplicación
     * @return Capacidades detectadas del dispositivo
     */
    fun detectCapabilities(context: Context): DeviceCapabilities {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        
        // RAM total en MB
        val totalRamMB = memInfo.totalMem / (1024 * 1024)
        
        // Resolución de pantalla real
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val displayMetrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(displayMetrics)
        val displayHeight = displayMetrics.heightPixels
        val displayWidth = displayMetrics.widthPixels
        
        // Información del chipset
        val chipset = detectChipset()
        
        // Verificar decodificadores de hardware disponibles
        val hardwareDecoderInfo = checkHardwareDecoders()
        
        Log.d(TAG, "Device Info:")
        Log.d(TAG, "  RAM: ${totalRamMB}MB")
        Log.d(TAG, "  Display: ${displayWidth}x${displayHeight}")
        Log.d(TAG, "  Chipset: $chipset")
        Log.d(TAG, "  Hardware Decoder: ${hardwareDecoderInfo.available}")
        Log.d(TAG, "  Max Decoder Height: ${hardwareDecoderInfo.maxHeight}")
        
        // Determinar límites reales basados en múltiples factores
        val (maxHeight, maxBitrate, reason) = determineRealLimits(
            totalRamMB = totalRamMB,
            displayHeight = displayHeight,
            chipset = chipset,
            hardwareMaxHeight = hardwareDecoderInfo.maxHeight,
            hardwareAvailable = hardwareDecoderInfo.available
        )
        
        Log.d(TAG, "Recommended Limits:")
        Log.d(TAG, "  Max Height: ${maxHeight}p")
        Log.d(TAG, "  Max Bitrate: ${maxBitrate / 1_000_000}Mbps")
        Log.d(TAG, "  Reason: $reason")
        
        return DeviceCapabilities(
            maxRecommendedHeight = maxHeight,
            maxRecommendedBitrate = maxBitrate,
            hardwareDecoderAvailable = hardwareDecoderInfo.available,
            totalRamMB = totalRamMB,
            displayHeightPixels = displayHeight,
            chipset = chipset,
            reason = reason
        )
    }

    /**
     * Información del decodificador de hardware
     */
    private data class HardwareDecoderInfo(
        val available: Boolean,
        val maxHeight: Int
    )

    /**
     * Verifica los decodificadores de hardware H.264/H.265 disponibles
     */
    private fun checkHardwareDecoders(): HardwareDecoderInfo {
        try {
            val codecList = MediaCodecList(MediaCodecList.ALL_CODECS)
            var maxHeight = 0
            var hwAvailable = false
            
            for (codecInfo in codecList.codecInfos) {
                if (codecInfo.isEncoder) continue
                
                // Solo buscar decodificadores de video H.264 y H.265
                val types = codecInfo.supportedTypes
                if (!types.any { it.equals("video/avc", true) || it.equals("video/hevc", true) }) {
                    continue
                }
                
                // Verificar si es decodificador de hardware
                val isHardware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    codecInfo.isHardwareAccelerated
                } else {
                    // En versiones antiguas, asumimos que si no es software, es hardware
                    !codecInfo.name.contains("OMX.google", ignoreCase = true) &&
                    !codecInfo.name.contains("c2.android", ignoreCase = true)
                }
                
                if (!isHardware) continue
                hwAvailable = true
                
                // Obtener capacidades de video
                for (type in types) {
                    if (!type.startsWith("video/")) continue
                    
                    try {
                        val capabilities = codecInfo.getCapabilitiesForType(type)
                        val videoCapabilities = capabilities.videoCapabilities ?: continue
                        
                        val codecMaxHeight = videoCapabilities.supportedHeights.upper
                        maxHeight = max(maxHeight, codecMaxHeight)
                        
                        Log.d(TAG, "HW Decoder: ${codecInfo.name} ($type) - Max: ${codecMaxHeight}p")
                    } catch (e: Exception) {
                        Log.w(TAG, "Error checking codec ${codecInfo.name}: ${e.message}")
                    }
                }
            }
            
            return HardwareDecoderInfo(hwAvailable, maxHeight)
        } catch (e: Exception) {
            Log.e(TAG, "Error checking hardware decoders: ${e.message}")
            return HardwareDecoderInfo(false, 0)
        }
    }

    /**
     * Detecta el chipset del dispositivo
     */
    private fun detectChipset(): String {
        val hardware = Build.HARDWARE.lowercase()
        val board = Build.BOARD.lowercase()
        val product = Build.PRODUCT.lowercase()
        val manufacturer = Build.MANUFACTURER.lowercase()
        
        return when {
            // MediaTek
            hardware.contains("mt") || board.contains("mt") || 
            product.contains("mediatek") -> "MediaTek"
            
            // Amlogic (común en TV boxes)
            hardware.contains("amlogic") || board.contains("amlogic") ||
            hardware.startsWith("s9") || hardware.startsWith("s8") -> "Amlogic"
            
            // Rockchip
            hardware.contains("rk") || board.contains("rk") ||
            hardware.contains("rockchip") -> "Rockchip"
            
            // Allwinner
            hardware.contains("sun") || board.contains("sun") ||
            hardware.contains("allwinner") -> "Allwinner"
            
            // Qualcomm
            hardware.contains("qcom") || board.contains("qcom") ||
            hardware.contains("msm") || hardware.contains("sdm") -> "Qualcomm"
            
            // Samsung Exynos
            hardware.contains("exynos") || board.contains("exynos") -> "Exynos"
            
            // Intel
            manufacturer.contains("intel") || hardware.contains("intel") -> "Intel"
            
            else -> Build.HARDWARE
        }
    }

    /**
     * Determina los límites reales basados en múltiples factores
     */
    @Suppress("UNUSED_VALUE")
    private fun determineRealLimits(
        totalRamMB: Long,
        displayHeight: Int,
        chipset: String,
        hardwareMaxHeight: Int,
        hardwareAvailable: Boolean
    ): Triple<Int, Long, String> {
        
        val reasons = mutableListOf<String>()
        var maxHeight = 2160 // Empezar asumiendo 4K
        var maxBitrate: Long
        
        // 1. Límite por RAM
        when {
            totalRamMB < 1000 -> {
                maxHeight = minOf(maxHeight, 480)
                maxBitrate = 2_000_000L
                reasons.add("RAM < 1GB → 480p máx")
            }
            totalRamMB < 1500 -> {
                maxHeight = minOf(maxHeight, 720)
                maxBitrate = 4_000_000L
                reasons.add("RAM < 1.5GB → 720p máx")
            }
            totalRamMB < 2000 -> {
                maxHeight = minOf(maxHeight, 1080)
                maxBitrate = 8_000_000L
                reasons.add("RAM < 2GB → 1080p máx")
            }
            totalRamMB < 3000 -> {
                maxHeight = minOf(maxHeight, 1080)
                maxBitrate = 10_000_000L
                reasons.add("RAM < 3GB → 1080p máx (alto bitrate)")
            }
        }
        
        // 2. Límite por chipset conocido
        when (chipset) {
            "MediaTek" -> {
                // MediaTek de gama baja tiende a tener problemas con 4K
                if (totalRamMB < 2000) {
                    maxHeight = minOf(maxHeight, 720)
                    maxBitrate = 4_000_000L
                    reasons.add("MediaTek bajo RAM → 720p máx")
                } else {
                    maxHeight = minOf(maxHeight, 1080)
                    maxBitrate = 8_000_000L
                    reasons.add("MediaTek → 1080p máx recomendado")
                }
            }
            "Amlogic" -> {
                // Amlogic S905 y similares dicen 4K pero funcionan mejor en 1080p
                if (totalRamMB < 2000) {
                    maxHeight = minOf(maxHeight, 1080)
                    maxBitrate = 6_000_000L
                    reasons.add("Amlogic bajo RAM → 1080p máx")
                }
            }
            "Rockchip" -> {
                // Similar a Amlogic
                if (totalRamMB < 2000) {
                    maxHeight = minOf(maxHeight, 1080)
                    maxBitrate = 6_000_000L
                    reasons.add("Rockchip bajo RAM → 1080p máx")
                }
            }
            "Allwinner" -> {
                // Allwinner tiende a ser más débil
                maxHeight = minOf(maxHeight, 1080)
                maxBitrate = 6_000_000L
                reasons.add("Allwinner → 1080p máx")
            }
        }
        
        // 3. Límite por decodificador de hardware
        if (hardwareAvailable && hardwareMaxHeight > 0) {
            if (hardwareMaxHeight < maxHeight) {
                maxHeight = hardwareMaxHeight
                reasons.add("HW decoder máx ${hardwareMaxHeight}p")
            }
        } else if (!hardwareAvailable) {
            // Sin decodificador de hardware, limitar mucho
            maxHeight = minOf(maxHeight, 480)
            maxBitrate = 2_000_000L
            reasons.add("Sin HW decoder → 480p máx")
        }
        
        // 4. Límite por resolución de pantalla
        // En Android TV la interfaz se reporta a 1080p aunque el panel físico sea 4K.
        // Si el decodificador de hardware soporta 4K (>=2160p), permitimos 4K.
        when {
            displayHeight <= 480 -> {
                maxHeight = minOf(maxHeight, 480)
                reasons.add("Pantalla ${displayHeight}p → 480p máx")
            }
            displayHeight <= 720 -> {
                maxHeight = minOf(maxHeight, 720)
                reasons.add("Pantalla ${displayHeight}p → 720p máx")
            }
            displayHeight <= 1080 && hardwareMaxHeight < 2160 -> {
                maxHeight = minOf(maxHeight, 1080)
                reasons.add("Pantalla ${displayHeight}p y HW < 4K → 1080p máx")
            }
        }
        
        // 5. Ajustar bitrate según altura final
        maxBitrate = when (maxHeight) {
            2160 -> 25_000_000L // 25 Mbps para 4K
            1440 -> 16_000_000L // 16 Mbps para 2K
            1080 -> 8_000_000L  // 8 Mbps para 1080p
            720  -> 4_000_000L  // 4 Mbps para 720p
            480  -> 2_000_000L  // 2 Mbps para 480p
            else -> 1_000_000L  // 1 Mbps por defecto
        }
        
        val reasonText = if (reasons.isEmpty()) "Sin restricciones" else reasons.joinToString("; ")
        return Triple(maxHeight, maxBitrate, reasonText)
    }

    /**
     * Convierte altura de píxeles a bitrate aproximado para esa calidad
     */
    fun heightToBitrate(height: Int): Long = when {
        height >= 2160 -> 25_000_000L // 4K
        height >= 1440 -> 16_000_000L // 2K
        height >= 1080 -> 8_000_000L  // 1080p
        height >= 720  -> 4_000_000L  // 720p
        height >= 480  -> 2_000_000L  // 480p
        else           -> 1_000_000L  // 360p y menor
    }

    /**
     * Convierte etiqueta de calidad a altura en píxeles
     */
    fun qualityLabelToHeight(label: String): Int {
        val clean = label.lowercase().replace("p", "").trim()
        return when {
            clean == "4k" || clean == "2160" -> 2160
            clean == "1440" || clean == "2k"  -> 1440
            clean == "1080" || clean == "fullhd" || clean == "full" -> 1080
            clean == "720" || clean == "hd" -> 720
            clean == "480" || clean == "sd" -> 480
            clean == "360" -> 360
            clean == "240" -> 240
            clean == "144" -> 144
            clean == "auto" -> 0 // Auto adaptativo
            else -> clean.toIntOrNull() ?: 0
        }
    }
}
