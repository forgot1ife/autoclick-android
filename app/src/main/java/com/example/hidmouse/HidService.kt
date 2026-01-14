package com.example.hidmouse

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import java.util.concurrent.Executors

class HidService : Service() {

    private val binder = LocalBinder()
    private var hidDevice: BluetoothHidDevice? = null
    private var bluetoothAdapter: BluetoothAdapter? = null
    
    // Status callback
    var onStatusChanged: ((String) -> Unit)? = null
    
    // Script State Callback
    var onScriptStateChanged: ((Boolean) -> Unit)? = null
    
    // Script Action Progress Callback
    var onActionProgress: ((String) -> Unit)? = null
    
    // Log callback
    var onLog: ((String) -> Unit)? = null

    companion object {
        const val TAG = "HidService"
        const val CHANNEL_ID = "HidServiceChannel"
        const val NOTIFICATION_ID = 1
    }
    
    // Script Executor
    private var scriptExecutor: ScriptExecutor? = null
    var isInitialized = false
        private set

    inner class LocalBinder : Binder() {
        fun getService(): HidService = this@HidService
    }

    override fun onBind(intent: Intent): IBinder {
        return binder
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, createNotification("蓝牙 HID 服务正在运行"))
        
        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = bluetoothManager.adapter
        
        initScriptExecutor()
    }
    
    private fun initScriptExecutor() {
        scriptExecutor = ScriptExecutor(
            sendReport = { dx, dy, left, right -> sendMouseReport(dx, dy, left, right) },
            sendKeyReport = { modifier, keyCodes -> sendKeyboardReport(modifier, keyCodes) },
            onStatusUpdate = { status -> 
                // Log detailed status
                onLog?.invoke(status)
            },
            onActionProgress = { actionDesc ->
                onActionProgress?.invoke(actionDesc)
            },
            onFinish = { 
                updateStatus("脚本执行完毕 (Finished)") 
                onLog?.invoke("脚本执行完毕")
                onScriptStateChanged?.invoke(false)
            }
        )
    }

    @SuppressLint("MissingPermission")
    fun initHidProfile() {
        if (bluetoothAdapter?.isEnabled == false) {
            updateStatus("错误: 蓝牙未开启")
            return
        }

        if (hidDevice != null) {
            updateStatus("HID 服务已就绪 (Ready)")
            checkConnectedDevices()
            isInitialized = true
            return
        }
        
        updateStatus("正在初始化 HID Profile...")

        bluetoothAdapter?.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (profile == BluetoothProfile.HID_DEVICE) {
                    hidDevice = proxy as BluetoothHidDevice
                    registerHidApp()
                    checkConnectedDevices()
                    isInitialized = true
                    updateStatus("HID 初始化成功")
                }
            }

            override fun onServiceDisconnected(profile: Int) {
                if (profile == BluetoothProfile.HID_DEVICE) {
                    hidDevice = null
                    isInitialized = false
                    updateStatus("状态: 服务断开 (Service Disconnected)")
                }
            }
        }, BluetoothProfile.HID_DEVICE)
    }

    @SuppressLint("MissingPermission")
    private fun registerHidApp() {
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "My Native Mouse",
            "Rust Provider",
            "Mouse",
            BluetoothHidDevice.SUBCLASS1_COMBO,
            HID_REPORT_DESC
        )

        val qos = BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_GUARANTEED,
            800, 9, 800, 9, 800
        )

        val callback = object : BluetoothHidDevice.Callback() {
            override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
                updateStatus("注册状态: $registered (Registered: $registered)")
                if (registered) {
                    checkConnectedDevices()
                }
            }

            override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
                val stateStr = when(state) {
                    BluetoothProfile.STATE_CONNECTED -> "已连接: ${device?.name} (Connected)"
                    BluetoothProfile.STATE_DISCONNECTED -> "已断开 (Disconnected)"
                    else -> "连接中... (Connecting...)"
                }
                updateStatus(stateStr)
            }
        }

        hidDevice?.registerApp(sdp, qos, qos, Executors.newCachedThreadPool(), callback)
    }

    @SuppressLint("MissingPermission")
    fun sendMouseReport(dx: Int, dy: Int, left: Boolean, right: Boolean) {
        val device = hidDevice ?: return
        val connectedDevices = device.connectedDevices
        if (connectedDevices.isEmpty()) return

        var buttons: Byte = 0
        if (left) buttons = (buttons.toInt() or 1).toByte()
        if (right) buttons = (buttons.toInt() or 2).toByte()

        val report = byteArrayOf(buttons, dx.toByte(), dy.toByte())
        device.sendReport(connectedDevices[0], 1, report)
    }
    
    @SuppressLint("MissingPermission")
    fun sendKeyboardReport(modifier: Byte, keyCodes: ByteArray) {
        val device = hidDevice ?: return
        val connectedDevices = device.connectedDevices
        if (connectedDevices.isEmpty()) return

        // Report format: [Modifier, Reserved, Key1, Key2, Key3, Key4, Key5, Key6]
        val report = ByteArray(8)
        report[0] = modifier
        report[1] = 0 // Reserved
        
        // Copy up to 6 keys
        val count = minOf(keyCodes.size, 6)
        for (i in 0 until count) {
            report[2 + i] = keyCodes[i]
        }
        
        device.sendReport(connectedDevices[0], 2, report)
    }

    @SuppressLint("MissingPermission")
    private fun checkConnectedDevices() {
        val device = hidDevice ?: return
        val connectedDevices = device.connectedDevices
        if (connectedDevices.isNotEmpty()) {
            updateStatus("已连接: ${connectedDevices[0].name} (Connected)")
        }
    }

    @SuppressLint("MissingPermission")
    fun getBondedDevices(): Set<BluetoothDevice>? {
        return bluetoothAdapter?.bondedDevices
    }

    @SuppressLint("MissingPermission")
    fun connectDevice(device: BluetoothDevice) {
        val hidDevice = this.hidDevice
        if (hidDevice == null) {
            onLog?.invoke("错误: HID 服务未就绪")
            return
        }
        
        try {
            onLog?.invoke("正在连接: ${device.name}...")
            updateStatus("正在连接 ${device.name}...")
            hidDevice.connect(device)
        } catch (e: Exception) {
            Log.e(TAG, "Connect failed", e)
            onLog?.invoke("连接失败: ${e.message}")
        }
    }
    
    fun runScript(script: Script) {
        onScriptStateChanged?.invoke(true)
        scriptExecutor?.execute(script)
    }
    
    fun stopScript() {
        scriptExecutor?.stop()
    }

    private fun updateStatus(msg: String) {
        Log.d(TAG, "Status: $msg")
        onStatusChanged?.invoke(msg)
        
        // Update notification
        val notification = createNotification(msg)
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                CHANNEL_ID,
                "Bluetooth HID Service Channel",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(serviceChannel)
        }
    }

    private fun createNotification(contentText: String): Notification {
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent, PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Bluetooth HID Mouse")
            .setContentText(contentText)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(pendingIntent)
            .build()
    }
    
    override fun onDestroy() {
        super.onDestroy()
        // We usually don't want to unregisterApp here if we want to keep it alive
        // But if Service is destroyed, the proxy will be closed anyway.
        // If user force stops app, this is called.
    }
}