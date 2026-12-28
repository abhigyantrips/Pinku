package org.winkwink.app

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.IntentFilter
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.os.ext.SdkExtensions
import android.provider.MediaStore
import android.provider.Settings
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {

    private lateinit var bridge: WinkWinkBridge
    private var nfcAdapter: NfcAdapter? = null
    private var nfcPendingIntent: PendingIntent? = null
    private var nfcFilters: Array<IntentFilter>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        bridge = WinkWinkBridge(applicationContext)
        super.onCreate(savedInstanceState)

        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        bridge.updateNfcAvailability(
            supported = nfcAdapter != null,
            enabled = nfcAdapter?.isEnabled == true,
        )

        if (nfcAdapter != null) {
            val intent = Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE
            } else {
                0
            }
            nfcPendingIntent = PendingIntent.getActivity(this, 0, intent, flags)
            nfcFilters = arrayOf(IntentFilter(NfcAdapter.ACTION_TAG_DISCOVERED))
        }
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, METHOD_CHANNEL)
            .setMethodCallHandler { call, result -> handleMethodCall(call, result) }

        EventChannel(flutterEngine.dartExecutor.binaryMessenger, EVENT_CHANNEL)
            .setStreamHandler(object : EventChannel.StreamHandler {
                override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
                    bridge.attachEventSink(events)
                }

                override fun onCancel(arguments: Any?) {
                    bridge.attachEventSink(null)
                }
            })
    }

    override fun onResume() {
        super.onResume()
        bridge.updateNfcAvailability(
            supported = nfcAdapter != null,
            enabled = nfcAdapter?.isEnabled == true,
        )
        nfcAdapter?.let { adapter ->
            val pi = nfcPendingIntent ?: return@let
            val filters = nfcFilters ?: return@let
            adapter.enableForegroundDispatch(this, pi, filters, null)
        }
    }

    override fun onPause() {
        super.onPause()
        nfcAdapter?.disableForegroundDispatch(this)
    }

    override fun onDestroy() {
        bridge.dispose()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != NfcAdapter.ACTION_TAG_DISCOVERED &&
            intent.action != NfcAdapter.ACTION_TECH_DISCOVERED &&
            intent.action != NfcAdapter.ACTION_NDEF_DISCOVERED
        ) {
            return
        }
        val tag: Tag? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        }
        if (tag != null) {
            bridge.handleNfcTag(tag)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_IMAGE && resultCode == Activity.RESULT_OK) {
            val uri = data?.data
            if (uri != null) {
                bridge.loadImageFromUri(uri)
            }
        }
    }

    private fun handleMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "getInitialState" -> {
                result.success(bridge.buildInitialPayload())
            }
            "pickImage" -> {
                launchImagePicker()
                result.success(null)
            }
            "selectPanel" -> {
                val panelId = call.argument<String>("panelId")
                if (panelId != null) {
                    bridge.selectPanel(panelId)
                }
                result.success(null)
            }
            "updateOptions" -> {
                @Suppress("UNCHECKED_CAST")
                val args = call.arguments as? Map<String, Any?> ?: emptyMap()
                bridge.updateOptions(args)
                result.success(null)
            }
            "resetAdjustments" -> {
                bridge.resetAdjustments()
                result.success(null)
            }
            "updateCustomPassword" -> {
                val value = call.argument<String>("value").orEmpty()
                bridge.updateCustomPassword(value)
                result.success(null)
            }
            "updateSkipSignalWait" -> {
                val skip = call.argument<Boolean>("skip") ?: false
                bridge.updateSkipSignalWait(skip)
                result.success(null)
            }
            "armInspect" -> {
                bridge.armInspect()
                result.success(null)
            }
            "cancelTransfer" -> {
                bridge.cancelTransfer()
                result.success(null)
            }
            "clearLogs" -> {
                bridge.clearLogs()
                result.success(null)
            }
            "openNfcSettings" -> {
                startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
                result.success(null)
            }
            else -> result.notImplemented()
        }
    }

    private fun launchImagePicker() {
        val usePhotoPicker = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            true
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 2
        } else {
            false
        }

        val intent = if (usePhotoPicker) {
            Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                type = "image/*"
            }
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_PICK_IMAGE)
    }

    companion object {
        private const val METHOD_CHANNEL = "org.winkwink.app/channel"
        private const val EVENT_CHANNEL = "org.winkwink.app/events"
        private const val REQ_PICK_IMAGE = 9501
    }
}
