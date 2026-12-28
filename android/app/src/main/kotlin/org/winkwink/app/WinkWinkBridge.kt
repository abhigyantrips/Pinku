package org.winkwink.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.nfc.Tag
import android.os.Build
import android.os.Handler
import android.os.Looper
import io.flutter.plugin.common.EventChannel
import org.winkwink.app.imaging.DitherAlgorithm
import org.winkwink.app.imaging.FitMode
import org.winkwink.app.imaging.ImageDitherer
import org.winkwink.app.imaging.ImageProcessOptions
import org.winkwink.app.protocol.EpdCatalog
import org.winkwink.app.protocol.EpdFlasher
import org.winkwink.app.protocol.EpdPanelSpec
import org.winkwink.app.protocol.FlashProgressListener
import org.winkwink.app.protocol.PaletteSpec
import org.winkwink.app.protocol.TagDiagnostics
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class NfcActionMode {
    IDLE,
    ARMED_INSPECT,
    TRANSFERRING,
    SUCCESS,
    ERROR,
}

/**
 * Holds all image, settings, and NFC transfer state for the Flutter UI bridge,
 * delegating hardware I/O to [EpdFlasher] and image processing to [ImageDitherer].
 */
class WinkWinkBridge(private val appContext: Context) {

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ditherExecutor = Executors.newSingleThreadExecutor()
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val nfcExecutor = Executors.newSingleThreadExecutor()
    private val cancelFlag = AtomicBoolean(false)
    private val ditherGeneration = AtomicInteger(0)

    @Volatile
    private var eventSink: EventChannel.EventSink? = null

    private var sourceBitmap: Bitmap? = null
    private var previewBitmap: Bitmap? = null
    private var previewPngBytes: ByteArray? = null

    private var selectedPanel: EpdPanelSpec = loadSavedPanel()
    private var options: ImageProcessOptions = loadSavedOptions()
    private var nfcMode: NfcActionMode = NfcActionMode.IDLE
    private var nfcSupported: Boolean = false
    private var nfcEnabled: Boolean = false
    private var statusMessage: String = "Pick an image or inspect your keychain"
    private var progressPercent: Int = 0
    private var signalPercent: Int = 0
    private var lastDiagnostics: TagDiagnostics? = null
    private var customPasswordHex: String = prefs.getString(KEY_CUSTOM_PWD, "").orEmpty()
    private var skipSignalWait: Boolean = prefs.getBoolean(KEY_SKIP_SIGNAL, false)
    private val logs = mutableListOf<String>()

    fun attachEventSink(sink: EventChannel.EventSink?) {
        eventSink = sink
        if (sink != null) {
            emitState()
            emitPreview()
        }
    }

    fun updateNfcAvailability(supported: Boolean, enabled: Boolean) {
        val changed = (nfcSupported != supported) || (nfcEnabled != enabled)
        nfcSupported = supported
        nfcEnabled = enabled
        if (changed) emitState()
    }

    fun buildInitialPayload(): Map<String, Any?> {
        val panels = EpdCatalog.ALL_PANELS.map { panel ->
            mapOf(
                "id" to panel.id,
                "displayName" to panel.displayName,
                "width" to panel.width,
                "height" to panel.height,
                "colorModel" to panel.colorModel.label,
                "palettes" to panel.palettes.map { pal ->
                    mapOf(
                        "name" to pal.name,
                        "colors" to pal.colors.toList(),
                    )
                },
            )
        }
        val algorithms = DitherAlgorithm.entries.map { mapOf("id" to it.name, "label" to it.label) }
        val fitModes = FitMode.entries.map { mapOf("id" to it.name, "label" to it.label) }

        return mapOf(
            "panels" to panels,
            "algorithms" to algorithms,
            "fitModes" to fitModes,
            "state" to buildStateMap(),
            "previewPng" to previewPngBytes,
        )
    }

    fun selectPanel(panelId: String) {
        selectedPanel = EpdCatalog.byId(panelId)
        options = options.copy(paletteIndex = 0)
        saveSettings()
        emitState()
        recomputePreview()
    }

    fun updateOptions(args: Map<String, Any?>) {
        val algName = args["algorithm"] as? String
        val fitName = args["fitMode"] as? String
        val rotation = (args["rotationDegrees"] as? Number)?.toInt()
        val brightness = (args["brightness"] as? Number)?.toInt()
        val contrast = (args["contrast"] as? Number)?.toFloat()
        val saturation = (args["saturation"] as? Number)?.toFloat()
        val ditherStrength = (args["ditherStrength"] as? Number)?.toFloat()
        val paletteIndex = (args["paletteIndex"] as? Number)?.toInt()

        options = options.copy(
            algorithm = if (algName != null) {
                DitherAlgorithm.entries.firstOrNull { it.name == algName } ?: options.algorithm
            } else options.algorithm,
            fitMode = if (fitName != null) {
                FitMode.entries.firstOrNull { it.name == fitName } ?: options.fitMode
            } else options.fitMode,
            rotationDegrees = rotation?.let { ((it % 360) + 360) % 360 } ?: options.rotationDegrees,
            brightness = brightness?.coerceIn(-50, 50) ?: options.brightness,
            contrast = contrast?.coerceIn(0.2f, 2.0f) ?: options.contrast,
            saturation = saturation?.coerceIn(0.0f, 2.0f) ?: options.saturation,
            ditherStrength = ditherStrength?.coerceIn(0.0f, 1.0f) ?: options.ditherStrength,
            paletteIndex = paletteIndex?.coerceIn(0, selectedPanel.palettes.lastIndex) ?: options.paletteIndex,
        )
        saveSettings()
        emitState()
        recomputePreview()
    }

    fun resetAdjustments() {
        options = ImageProcessOptions(paletteIndex = options.paletteIndex)
        saveSettings()
        emitState()
        recomputePreview()
    }

    fun updateCustomPassword(value: String) {
        customPasswordHex = value
            .filter { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' }
            .take(30)
        saveSettings()
        emitState()
    }

    fun updateSkipSignalWait(skip: Boolean) {
        skipSignalWait = skip
        saveSettings()
        emitState()
    }

    fun armInspect() {
        if (nfcMode == NfcActionMode.TRANSFERRING) return
        nfcMode = NfcActionMode.ARMED_INSPECT
        statusMessage = "Hold keychain to back of phone to read specs…"
        emitState()
    }

    fun cancelTransfer() {
        if (nfcMode == NfcActionMode.ARMED_INSPECT) {
            nfcMode = NfcActionMode.IDLE
            statusMessage = sourceBitmap?.let {
                "Image loaded (${it.width}×${it.height}). Hold keychain to phone to flash."
            } ?: "Pick an image or inspect your keychain"
            emitState()
            return
        }
        cancelFlag.set(true)
    }

    fun clearLogs() {
        logs.clear()
        emitState()
    }

    fun loadImageFromUri(uri: Uri) {
        val resolver = appContext.contentResolver
        ioExecutor.execute {
            try {
                val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val src = ImageDecoder.createSource(resolver, uri)
                    ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                        decoder.isMutableRequired = true
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                } else {
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }
                mainHandler.post {
                    if (bmp != null) {
                        sourceBitmap = bmp
                        if (nfcMode != NfcActionMode.TRANSFERRING) {
                            nfcMode = NfcActionMode.IDLE
                        }
                        statusMessage = "Image loaded (${bmp.width}×${bmp.height}). Hold keychain to phone to flash."
                        appendLogInternal("Loaded image ${bmp.width}x${bmp.height}")
                        emitState()
                        recomputePreview()
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    statusMessage = "Could not load image: ${e.message}"
                    appendLogInternal("Image load error: ${e.message}")
                    emitState()
                }
            }
        }
    }

    fun handleNfcTag(tag: Tag) {
        if (nfcMode == NfcActionMode.TRANSFERRING) {
            appendLog("Ignored NFC tap while transfer in progress")
            return
        }

        val src = sourceBitmap
        val inspectOnly = (nfcMode == NfcActionMode.ARMED_INSPECT) || (src == null)

        cancelFlag.set(false)
        nfcMode = NfcActionMode.TRANSFERRING
        progressPercent = 0
        signalPercent = 0

        if (inspectOnly) {
            statusMessage = "Reading keychain info…"
            appendLogInternal("--- Inspecting NFC tag ---")
            emitState()

            nfcExecutor.execute {
                try {
                    val diag = EpdFlasher(appContext, cancelFlag).inspectTag(tag, onLog = ::appendLog)
                    mainHandler.post {
                        lastDiagnostics = diag
                        diag.detectedPanel?.let { detected ->
                            if (detected.id != selectedPanel.id) {
                                selectedPanel = detected
                                options = options.copy(paletteIndex = 0)
                                saveSettings()
                                recomputePreview()
                            }
                        }
                        nfcMode = NfcActionMode.SUCCESS
                        progressPercent = 100
                        statusMessage = "Detected ${diag.detectedPanel?.displayName ?: "Unknown panel"} (SN: ${diag.snAscii.ifBlank { "n/a" }})"
                        emitState()
                    }
                } catch (e: Exception) {
                    mainHandler.post {
                        nfcMode = NfcActionMode.ERROR
                        statusMessage = e.message ?: "Failed to inspect keychain"
                        appendLogInternal("Inspect failed: ${e.message}")
                        emitState()
                    }
                }
            }
            return
        }

        val currentPanel = selectedPanel
        val currentOpts = options
        val currentPreview = previewBitmap
        val pwdOverride = customPasswordHex
        val skipSig = skipSignalWait

        statusMessage = "Starting NFC transfer — hold steady!"
        appendLogInternal("--- Starting flash (${currentPanel.id}) ---")
        emitState()

        nfcExecutor.execute {
            try {
                val diag = EpdFlasher(appContext, cancelFlag).flashImage(
                    tag = tag,
                    selectedPanel = currentPanel,
                    customPasswordHex = pwdOverride,
                    skipSignalWait = skipSig,
                    bitmapProvider = { activePanel ->
                        val palIdx = currentOpts.paletteIndex.coerceIn(0, activePanel.palettes.lastIndex)
                        val pal: PaletteSpec = activePanel.palettes[palIdx]
                        if (activePanel.id == currentPanel.id && currentPreview != null &&
                            currentPreview.width == activePanel.width &&
                            currentPreview.height == activePanel.height
                        ) {
                            currentPreview to pal
                        } else {
                            appendLog("Auto-reprocessing image for detected panel ${activePanel.id} (${activePanel.width}x${activePanel.height})")
                            val reRendered = ImageDitherer.process(src, activePanel.width, activePanel.height, pal, currentOpts)
                            val png = encodePng(reRendered)
                            mainHandler.post {
                                selectedPanel = activePanel
                                previewBitmap = reRendered
                                previewPngBytes = png
                                saveSettings()
                                emitState()
                                emitPreview()
                            }
                            reRendered to pal
                        }
                    },
                    listener = object : FlashProgressListener {
                        override fun onStatus(message: String) {
                            mainHandler.post {
                                statusMessage = message
                                emitState()
                            }
                        }

                        override fun onProgress(percent: Int) {
                            mainHandler.post {
                                if (progressPercent != percent) {
                                    progressPercent = percent
                                    emitState()
                                }
                            }
                        }

                        override fun onSignal(percent: Int) {
                            mainHandler.post {
                                if (signalPercent != percent) {
                                    signalPercent = percent
                                    emitState()
                                }
                            }
                        }

                        override fun onTagIdentified(diag: TagDiagnostics) {
                            mainHandler.post {
                                lastDiagnostics = diag
                                emitState()
                            }
                        }

                        override fun onLog(line: String) {
                            appendLog(line)
                        }
                    },
                )
                mainHandler.post {
                    lastDiagnostics = diag
                    nfcMode = NfcActionMode.SUCCESS
                    emitState()
                }
            } catch (e: Exception) {
                mainHandler.post {
                    nfcMode = NfcActionMode.ERROR
                    statusMessage = e.message ?: "NFC transfer failed"
                    appendLogInternal("Flash error: ${e.message}")
                    emitState()
                }
            }
        }
    }

    fun dispose() {
        cancelFlag.set(true)
        ditherExecutor.shutdownNow()
        ioExecutor.shutdownNow()
        nfcExecutor.shutdownNow()
    }

    private fun recomputePreview() {
        val src = sourceBitmap ?: return
        val panel = selectedPanel
        val opts = options
        val palIdx = opts.paletteIndex.coerceIn(0, panel.palettes.lastIndex)
        val palette = panel.palettes[palIdx]
        val gen = ditherGeneration.incrementAndGet()

        ditherExecutor.execute {
            if (ditherGeneration.get() != gen) return@execute
            val result = ImageDitherer.process(src, panel.width, panel.height, palette, opts)
            if (ditherGeneration.get() != gen) return@execute
            val png = encodePng(result)
            mainHandler.post {
                if (ditherGeneration.get() != gen) return@post
                previewBitmap = result
                previewPngBytes = png
                emitPreview()
            }
        }
    }

    private fun encodePng(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    private fun appendLog(line: String) {
        mainHandler.post {
            appendLogInternal(line)
            emitState()
        }
    }

    private fun appendLogInternal(line: String) {
        logs.add(line)
        if (logs.size > 120) {
            logs.removeAt(0)
        }
    }

    private fun emitState() {
        val sink = eventSink ?: return
        sink.success(
            mapOf(
                "type" to "state",
                "state" to buildStateMap(),
            )
        )
    }

    private fun emitPreview() {
        val sink = eventSink ?: return
        val png = previewPngBytes ?: return
        val bmp = previewBitmap ?: return
        sink.success(
            mapOf(
                "type" to "preview",
                "png" to png,
                "width" to bmp.width,
                "height" to bmp.height,
                "panelId" to selectedPanel.id,
            )
        )
    }

    private fun buildStateMap(): Map<String, Any?> {
        val diagMap = lastDiagnostics?.let { diag ->
            mapOf(
                "uidHex" to diag.uidHex,
                "deviceName" to diag.firmware.deviceName,
                "apiVersion" to diag.firmware.apiVersionString,
                "compressionSupported" to diag.firmware.compressionSupported,
                "compressionWindowSize" to diag.firmware.compressionWindowSize,
                "eepromSizeBytes" to diag.firmware.eepromSizeBytes,
                "authRequired" to diag.firmware.authRequired,
                "signalMeasureSupported" to diag.firmware.signalMeasureSupported,
                "snAscii" to diag.snAscii,
                "snHead" to diag.snHead,
                "detectedPanelId" to diag.detectedPanel?.id,
                "detectedPanelName" to diag.detectedPanel?.displayName,
                "hasKnownAuthCode" to diag.hasKnownAuthCode,
            )
        }
        return mapOf(
            "nfcSupported" to nfcSupported,
            "nfcEnabled" to nfcEnabled,
            "hasImage" to (sourceBitmap != null),
            "sourceWidth" to (sourceBitmap?.width ?: 0),
            "sourceHeight" to (sourceBitmap?.height ?: 0),
            "selectedPanelId" to selectedPanel.id,
            "options" to mapOf(
                "algorithm" to options.algorithm.name,
                "fitMode" to options.fitMode.name,
                "rotationDegrees" to options.rotationDegrees,
                "brightness" to options.brightness,
                "contrast" to options.contrast.toDouble(),
                "saturation" to options.saturation.toDouble(),
                "ditherStrength" to options.ditherStrength.toDouble(),
                "paletteIndex" to options.paletteIndex,
            ),
            "nfcMode" to nfcMode.name,
            "statusMessage" to statusMessage,
            "progressPercent" to progressPercent,
            "signalPercent" to signalPercent,
            "lastDiagnostics" to diagMap,
            "customPasswordHex" to customPasswordHex,
            "skipSignalWait" to skipSignalWait,
            "logs" to logs.toList(),
        )
    }

    private fun loadSavedPanel(): EpdPanelSpec {
        val id = prefs.getString(KEY_PANEL_ID, EpdCatalog.E0154A66.id) ?: EpdCatalog.E0154A66.id
        return EpdCatalog.byId(id)
    }

    private fun loadSavedOptions(): ImageProcessOptions {
        val algName = prefs.getString(KEY_ALGORITHM, DitherAlgorithm.FLOYD_STEINBERG.name)
        val fitName = prefs.getString(KEY_FIT_MODE, FitMode.CROP_FILL.name)
        val alg = DitherAlgorithm.entries.firstOrNull { it.name == algName } ?: DitherAlgorithm.FLOYD_STEINBERG
        val fit = FitMode.entries.firstOrNull { it.name == fitName } ?: FitMode.CROP_FILL
        return ImageProcessOptions(
            algorithm = alg,
            fitMode = fit,
            rotationDegrees = prefs.getInt(KEY_ROTATION, 0),
            brightness = prefs.getInt(KEY_BRIGHTNESS, 0),
            contrast = prefs.getFloat(KEY_CONTRAST, 1.0f),
            saturation = prefs.getFloat(KEY_SATURATION, 1.0f),
            ditherStrength = prefs.getFloat(KEY_DITHER_STRENGTH, 0.85f),
            paletteIndex = prefs.getInt(KEY_PALETTE_INDEX, 0),
        )
    }

    private fun saveSettings() {
        prefs.edit()
            .putString(KEY_PANEL_ID, selectedPanel.id)
            .putString(KEY_ALGORITHM, options.algorithm.name)
            .putString(KEY_FIT_MODE, options.fitMode.name)
            .putInt(KEY_ROTATION, options.rotationDegrees)
            .putInt(KEY_BRIGHTNESS, options.brightness)
            .putFloat(KEY_CONTRAST, options.contrast)
            .putFloat(KEY_SATURATION, options.saturation)
            .putFloat(KEY_DITHER_STRENGTH, options.ditherStrength)
            .putInt(KEY_PALETTE_INDEX, options.paletteIndex)
            .putString(KEY_CUSTOM_PWD, customPasswordHex)
            .putBoolean(KEY_SKIP_SIGNAL, skipSignalWait)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "winkwink_prefs"
        private const val KEY_PANEL_ID = "panel_id"
        private const val KEY_ALGORITHM = "algorithm"
        private const val KEY_FIT_MODE = "fit_mode"
        private const val KEY_ROTATION = "rotation"
        private const val KEY_BRIGHTNESS = "brightness"
        private const val KEY_CONTRAST = "contrast"
        private const val KEY_SATURATION = "saturation"
        private const val KEY_DITHER_STRENGTH = "dither_strength"
        private const val KEY_PALETTE_INDEX = "palette_index"
        private const val KEY_CUSTOM_PWD = "custom_pwd"
        private const val KEY_SKIP_SIGNAL = "skip_signal"
    }
}
