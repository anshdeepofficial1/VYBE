/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import chromahub.rhythm.app.shared.data.model.PlaybackLocation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Utility class to manage audio output devices and reliable Bluetooth routing
 */
class AudioDeviceManager(private val context: Context) {
    private val TAG = "AudioDeviceManager"

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter = bluetoothManager?.adapter

    // Device lists
    private val _availableDevices = MutableStateFlow<List<PlaybackLocation>>(emptyList())
    val availableDevices: StateFlow<List<PlaybackLocation>> = _availableDevices.asStateFlow()

    private val _currentDevice = MutableStateFlow<PlaybackLocation?>(null)
    val currentDevice: StateFlow<PlaybackLocation?> = _currentDevice.asStateFlow()

    // Device reconnect detection
    private val _deviceReconnected = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val deviceReconnected: SharedFlow<String> = _deviceReconnected.asSharedFlow()
    private val recentlyDisconnectedDeviceTypes = mutableSetOf<Int>()

    // Default device IDs
    companion object {
        const val DEVICE_SPEAKER = "speaker"
        const val DEVICE_WIRED_HEADSET = "wired_headset"
        const val DEVICE_BLUETOOTH_PREFIX = "bt_"
        const val DEVICE_USB_PREFIX = "usb_"
    }

    private var isManuallySelected = false

    // Comprehensive receiver for Bluetooth, headset plug, and noisy events
    private val audioRoutingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            Log.d(TAG, "Audio routing broadcast received: $action")
            // Refresh available and active devices immediately on connection/disconnection
            refreshDevices(force = true)
        }
    }

    init {
        // Ensure audio mode is NORMAL for high fidelity music streaming
        try {
            audioManager.mode = AudioManager.MODE_NORMAL
        } catch (_: Exception) {}

        refreshDevices()

        // Register for audio routing broadcasts
        try {
            val filter = IntentFilter().apply {
                addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                addAction(AudioManager.ACTION_HEADSET_PLUG)
                addAction(android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(android.bluetooth.BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED)
                addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(android.bluetooth.BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
                addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction("android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED")
            }
            androidx.core.content.ContextCompat.registerReceiver(
                context,
                audioRoutingReceiver,
                filter,
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error registering audio routing receiver: ${e.message}", e)
        }

        // Register AudioDeviceCallback for reactive device change detection (API 23+)
        try {
            audioManager.registerAudioDeviceCallback(object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    addedDevices?.let { devices ->
                        for (device in devices) {
                            val isBtSink = device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || 
                                device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || 
                                (Build.VERSION.SDK_INT >= 31 && (device.type == AudioDeviceInfo.TYPE_BLE_HEADSET || device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
                            if (device.isSink && (recentlyDisconnectedDeviceTypes.remove(device.type) || isBtSink)) {
                                val deviceName = when (device.type) {
                                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth"
                                    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired"
                                    else -> "Audio"
                                }
                                Log.d(TAG, "Device reconnected: $deviceName (type=${device.type})")
                                _deviceReconnected.tryEmit(deviceName)
                            }
                        }
                    }
                    refreshDevices(force = true)
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    removedDevices?.let { devices ->
                        for (device in devices) {
                            if (device.isSink && device.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                                recentlyDisconnectedDeviceTypes.add(device.type)
                                Log.d(TAG, "Device disconnected: type=${device.type}")
                            }
                        }
                    }
                    Handler(Looper.getMainLooper()).postDelayed({
                        recentlyDisconnectedDeviceTypes.clear()
                    }, 5 * 60 * 1000L)
                    refreshDevices(force = true)
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            Log.e(TAG, "Error registering AudioDeviceCallback: ${e.message}", e)
        }
    }

    /**
     * Show the native Android media output switcher
     */
    fun showOutputSwitcherDialog() {
        try {
            OutputSwitcherHelper.showOutputSwitcher(context)
        } catch (e: Exception) {
            Log.e(TAG, "Error showing output switcher dialog: ${e.message}", e)
        }
    }

    /**
     * Refresh the list of available audio devices
     */
    fun refreshDevices(force: Boolean = false) {
        if (force) {
            isManuallySelected = false
        }
        try {
            val devices = mutableListOf<PlaybackLocation>()

            // 1. Phone Speaker is always present
            devices.add(
                PlaybackLocation(
                    id = DEVICE_SPEAKER,
                    name = "Phone Speaker",
                    icon = 0
                )
            )

            // 2. Wired headphones/headset
            if (isWiredHeadsetConnected()) {
                devices.add(
                    PlaybackLocation(
                        id = DEVICE_WIRED_HEADSET,
                        name = "Wired Headphones",
                        icon = 0
                    )
                )
            }

            // 3. Connected Bluetooth devices
            val bluetoothDevices = getConnectedBluetoothDevices()
            for ((name, id) in bluetoothDevices) {
                devices.add(
                    PlaybackLocation(
                        id = id,
                        name = name,
                        icon = 0
                    )
                )
            }

            // 4. USB Audio
            try {
                val usbDevices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter {
                    (it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                     it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                     it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY) && it.isSink
                }
                for (usb in usbDevices) {
                    val name = usb.productName?.toString()?.takeIf { it.isNotBlank() } ?: "USB DAC / Audio"
                    devices.add(
                        PlaybackLocation(
                            id = "${DEVICE_USB_PREFIX}${usb.id}",
                            name = name,
                            icon = 0
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error checking USB audio devices: ${e.message}", e)
            }

            _availableDevices.value = devices
            detectActiveDevice(devices)
        } catch (e: Exception) {
            Log.e(TAG, "Error refreshing audio devices: ${e.message}", e)
        }
    }

    /**
     * Check if a wired headset is connected
     */
    fun isWiredHeadsetConnected(): Boolean {
        return try {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                (it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                 it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES) && it.isSink
            }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Check if audio is currently routing to a Bluetooth device
     */
    fun isBluetoothActive(): Boolean {
        return try {
            val isA2dpOn = try { audioManager.isBluetoothA2dpOn } catch (_: Exception) { false }
            if (isA2dpOn) return true
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            devices.any { device ->
                device.isSink && isBluetoothAudioDevice(device.type)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking Bluetooth active status: ${e.message}", e)
            false
        }
    }

    private fun isBluetoothAudioDevice(type: Int): Boolean {
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER) {
                return true
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (type == AudioDeviceInfo.TYPE_BLE_BROADCAST) {
                return true
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (type == AudioDeviceInfo.TYPE_HEARING_AID) {
                return true
            }
        }
        return false
    }

    /**
     * Get a list of connected Bluetooth audio devices with actual product names
     */
    private fun getConnectedBluetoothDevices(): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        val seenNames = mutableSetOf<String>()

        // 1. Direct query from AudioManager (API 23+, requires NO special permissions)
        try {
            val audioDevices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val btSinks = audioDevices.filter { it.isSink && isBluetoothAudioDevice(it.type) }

            for (device in btSinks) {
                val rawName = device.productName?.toString()?.trim()
                val name = if (!rawName.isNullOrBlank()) rawName else "Bluetooth Audio"
                val normalized = name.lowercase()

                if (!seenNames.contains(normalized)) {
                    seenNames.add(normalized)
                    val id = "${DEVICE_BLUETOOTH_PREFIX}${device.id}"
                    result.add(Pair(name, id))
                    Log.d(TAG, "Found connected Bluetooth sink: $name (id=$id, type=${device.type})")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error querying AudioManager for Bluetooth sinks: ${e.message}", e)
        }

        // 2. Bonded devices lookup as secondary information if permitted
        try {
            val hasPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            } else {
                context.checkSelfPermission(Manifest.permission.BLUETOOTH) == PackageManager.PERMISSION_GRANTED
            }

            if (hasPermission && bluetoothAdapter != null && bluetoothAdapter.isEnabled) {
                val bonded = try { bluetoothAdapter.bondedDevices } catch (_: SecurityException) { null }
                if (bonded != null) {
                    for (dev in bonded) {
                        try {
                            val isAudio = dev.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO
                            if (isAudio) {
                                val devName = dev.name?.trim() ?: "Bluetooth Device"
                                val normalized = devName.lowercase()
                                if (!seenNames.contains(normalized)) {
                                    seenNames.add(normalized)
                                    val devAddress = try { dev.address } catch (_: SecurityException) { "${devName.hashCode()}" }
                                    result.add(Pair(devName, "${DEVICE_BLUETOOTH_PREFIX}$devAddress"))
                                }
                            }
                        } catch (_: Exception) {}
                    }
                }
            }
        } catch (_: Exception) {}

        return result
    }

    /**
     * Find the specific Bluetooth device that is currently active
     */
    private fun findActiveBluetoothDevice(devices: List<PlaybackLocation>): PlaybackLocation? {
        val bluetoothDevices = devices.filter { it.id.startsWith(DEVICE_BLUETOOTH_PREFIX) }
        if (bluetoothDevices.isEmpty()) return null

        try {
            val audioDevices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val activeBtSinks = audioDevices.filter { it.isSink && isBluetoothAudioDevice(it.type) }

            if (activeBtSinks.isNotEmpty()) {
                val activeSinkName = activeBtSinks.first().productName?.toString()?.trim()
                if (!activeSinkName.isNullOrBlank()) {
                    val match = bluetoothDevices.find {
                        it.name.equals(activeSinkName, ignoreCase = true) ||
                        it.name.contains(activeSinkName, ignoreCase = true) ||
                        activeSinkName.contains(it.name, ignoreCase = true)
                    }
                    if (match != null) {
                        return match
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error matching active Bluetooth device: ${e.message}", e)
        }

        return bluetoothDevices.firstOrNull()
    }

    /**
     * Detect which audio device is actually active
     */
    private fun detectActiveDevice(devices: List<PlaybackLocation>) {
        try {
            if (isManuallySelected) {
                Handler(Looper.getMainLooper()).postDelayed({
                    isManuallySelected = false
                }, 8000)
                return
            }

            val isUsbActive = try {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                    (it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                     it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                     it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY) && it.isSink
                }
            } catch (_: Exception) { false }

            val isBluetoothActive = isBluetoothActive()
            val isWiredHeadsetActive = isWiredHeadsetConnected()

            val activeDevice = when {
                isUsbActive -> devices.find { it.id.startsWith(DEVICE_USB_PREFIX) }
                isBluetoothActive -> findActiveBluetoothDevice(devices) ?: devices.find { it.id.startsWith(DEVICE_BLUETOOTH_PREFIX) }
                isWiredHeadsetActive -> devices.find { it.id == DEVICE_WIRED_HEADSET }
                else -> devices.find { it.id == DEVICE_SPEAKER }
            } ?: devices.find { it.id == DEVICE_SPEAKER }

            activeDevice?.let { device ->
                if (_currentDevice.value?.id != device.id || _currentDevice.value?.name != device.name) {
                    Log.d(TAG, "Active device detected: ${device.name} (id=${device.id})")
                    _currentDevice.value = device
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error detecting active device: ${e.message}", e)
        }
    }

    /**
     * Set the current audio output device
     */
    fun setCurrentDevice(device: PlaybackLocation) {
        Log.d(TAG, "Setting current device to: ${device.name}")
        _currentDevice.value = device
        isManuallySelected = true

        // Ensure audio mode remains NORMAL for media playback
        try {
            audioManager.mode = AudioManager.MODE_NORMAL
        } catch (_: Exception) {}

        // For switching outputs reliably across Bluetooth, USB DAC, and speakers,
        // invoke the native Android media output dialog
        showOutputSwitcherDialog()
    }

    // Clean up when no longer needed
    fun cleanup() {
        try {
            context.unregisterReceiver(audioRoutingReceiver)
        } catch (_: Exception) {}

        try {
            audioManager.mode = AudioManager.MODE_NORMAL
        } catch (_: Exception) {}
    }
}
