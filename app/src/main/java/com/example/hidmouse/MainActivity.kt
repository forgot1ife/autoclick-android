package com.example.hidmouse

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.cardview.widget.CardView
import com.google.gson.Gson
import com.google.zxing.integration.android.IntentIntegrator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.widget.ScrollView

class MainActivity : AppCompatActivity() {

    private var hidService: HidService? = null
    private var isBound = false
    
    private lateinit var tvStatus: TextView
    private lateinit var tvLogs: TextView
    private lateinit var tvDeviceName: TextView
    private lateinit var tvScriptPreview: TextView
    private lateinit var svScriptPreview: ScrollView
    private lateinit var btnInit: Button
    
    private val actionLogList = java.util.LinkedList<String>()
    private val dateFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())
    private lateinit var btnConnectHost: Button
    private lateinit var btnDiscoverable: Button
    private lateinit var btnScan: Button
    private lateinit var btnLoadFile: Button
    private lateinit var btnHelp: Button
    private lateinit var btnRunScript: Button
    private lateinit var btnStopScript: Button
    private lateinit var cardScriptPreview: CardView
    
    private var lastX = 0f
    private var lastY = 0f
    private var isScriptRunning = false
    private var hasRunScript = false
    private var loadedScript: Script? = null
    private var scriptSummary = ""
    
    // Keep local adapter ref just for name and bonded devices check if needed
    private var bluetoothAdapter: BluetoothAdapter? = null

    companion object {
        const val TAG = "HidMouse"
        const val PERMISSION_REQUEST_CODE = 100
        const val DISCOVERABLE_REQUEST_CODE = 101
        const val FILE_PICKER_REQUEST_CODE = 102
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(className: ComponentName, service: IBinder) {
            val binder = service as HidService.LocalBinder
            hidService = binder.getService()
            isBound = true
            
            // Set status callback
            hidService?.onStatusChanged = { status ->
                runOnUiThread { 
                    tvStatus.text = status 
                    updateButtonStates()
                }
            }
            
            // Set script state callback
            hidService?.onScriptStateChanged = { isRunning ->
                runOnUiThread {
                    isScriptRunning = isRunning
                    if (isRunning) {
                        // Clear log when start
                        actionLogList.clear()
                        tvScriptPreview.text = ""
                    } else {
                        hasRunScript = true
                        // Keep log or show summary? User asked for record, so keep log is better or show summary?
                        // "记录在里面可以上下滚动" implies keep the log. 
                        // But maybe append summary at the end?
                        // Let's just keep the log for now as "History"
                    }
                    updateButtonStates()
                }
            }
            
            // Set action progress callback
            hidService?.onActionProgress = { actionDesc ->
                runOnUiThread {
                    val time = dateFormat.format(Date())
                    val logLine = "[$time] $actionDesc"
                    
                    actionLogList.add(logLine)
                    if (actionLogList.size > 30) {
                        actionLogList.removeFirst()
                    }
                    
                    val fullLog = actionLogList.joinToString("\n")
                    tvScriptPreview.text = fullLog
                    
                    // Auto scroll to bottom
                    svScriptPreview.post { 
                        svScriptPreview.fullScroll(View.FOCUS_DOWN)
                    }
                }
            }
            
            // Set log callback
            hidService?.onLog = { logMsg ->
                runOnUiThread {
                    tvLogs.append("\n$logMsg")
                }
            }
            
            // Try to init HID if we already have permissions
            if (hasBluetoothPermissions()) {
                hidService?.initHidProfile()
            }
        }

        override fun onServiceDisconnected(arg0: ComponentName) {
            isBound = false
            hidService = null
            isScriptRunning = false
            updateButtonStates()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Initialize views
        tvStatus = findViewById(R.id.tvStatus)
        tvLogs = findViewById(R.id.tvLogs)
        tvDeviceName = findViewById(R.id.tvDeviceName)
        tvScriptPreview = findViewById(R.id.tvScriptPreview)
        svScriptPreview = findViewById(R.id.svScriptPreview)
        btnInit = findViewById(R.id.btnInit)
        btnConnectHost = findViewById(R.id.btnConnectHost)
        btnDiscoverable = findViewById(R.id.btnDiscoverable)
        btnScan = findViewById(R.id.btnScan)
        btnLoadFile = findViewById(R.id.btnLoadFile)
        btnHelp = findViewById(R.id.btnHelp)
        btnRunScript = findViewById(R.id.btnRunScript)
        btnStopScript = findViewById(R.id.btnStopScript)
        cardScriptPreview = findViewById(R.id.cardScriptPreview)
        
        val touchPad = findViewById<View>(R.id.touchPad)
        val btnLeft = findViewById<Button>(R.id.btnLeftClick)
        val btnRight = findViewById<Button>(R.id.btnRightClick)

        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = bluetoothManager.adapter

        // Start and Bind Service
        val intent = Intent(this, HidService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        bindService(intent, connection, Context.BIND_AUTO_CREATE)

        updateDeviceName()
        updateButtonStates()

        // Set up button listeners
        btnInit.setOnClickListener {
            checkPermissionsAndInit()
        }

        btnConnectHost.setOnClickListener {
            showDeviceSelectionDialog()
        }

        btnDiscoverable.setOnClickListener {
            requestDiscoverable()
        }
        
        btnScan.setOnClickListener {
            startScan()
        }

        btnLoadFile.setOnClickListener {
            startFilePicker()
        }
        
        btnHelp.setOnClickListener {
            startActivity(Intent(this, HelpActivity::class.java))
        }

        btnRunScript.setOnClickListener {
            loadedScript?.let { script ->
                tvLogs.append("\n开始执行脚本...")
                hidService?.runScript(script)
            }
        }

        btnStopScript.setOnClickListener {
            hidService?.stopScript()
            tvLogs.append("\n脚本已停止")
        }

        // Touchpad listener
        touchPad.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.x
                    lastY = event.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.x - lastX).toInt()
                    val dy = (event.y - lastY).toInt()
                    
                    if (dx != 0 || dy != 0) {
                        val safeDx = dx.coerceIn(-127, 127)
                        val safeDy = dy.coerceIn(-127, 127)
                        hidService?.sendMouseReport(safeDx, safeDy, false, false)
                        lastX = event.x
                        lastY = event.y
                    }
                    true
                }
                else -> true
            }
        }

        btnLeft.setOnClickListener { sendClick(true) }
        btnRight.setOnClickListener { sendClick(false) }
    }
    
    override fun onDestroy() {
        super.onDestroy()
        if (isBound) {
            // Remove callbacks to avoid leak
            hidService?.onStatusChanged = null
            hidService?.onLog = null
            hidService?.onScriptStateChanged = null
            unbindService(connection)
            isBound = false
        }
    }

    private fun updateButtonStates() {
        val serviceReady = hidService?.isInitialized == true
        val hasScript = loadedScript != null
        
        // Init button
        btnInit.isEnabled = !serviceReady
        btnInit.text = if (serviceReady) "HID 已初始化" else "初始化 HID"
        
        // Connect button
        btnConnectHost.visibility = if (serviceReady) View.VISIBLE else View.GONE
        
        // Discoverable button
        btnDiscoverable.visibility = if (serviceReady) View.VISIBLE else View.GONE
        
        // Script buttons
        if (isScriptRunning) {
            btnRunScript.text = "执行中..."
            btnRunScript.isEnabled = false
            btnStopScript.isEnabled = true
        } else {
            btnRunScript.text = if (hasRunScript) "再次执行" else "执行"
            btnRunScript.isEnabled = serviceReady && hasScript
            btnStopScript.isEnabled = false
        }
        
        // Scan and load buttons always enabled when service is ready
        btnScan.isEnabled = serviceReady && !isScriptRunning
        btnLoadFile.isEnabled = serviceReady && !isScriptRunning
    }

    private fun sendClick(isLeft: Boolean) {
        // Press
        hidService?.sendMouseReport(0, 0, isLeft, !isLeft)
        // Release after 50ms
        tvStatus.postDelayed({
            hidService?.sendMouseReport(0, 0, false, false)
        }, 50)
    }

    private fun startFilePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "*/*"))
        }
        startActivityForResult(intent, FILE_PICKER_REQUEST_CODE)
    }

    private fun startScan() {
        val integrator = IntentIntegrator(this)
        integrator.setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
        integrator.setPrompt("扫描脚本二维码")
        integrator.setCameraId(0)
        integrator.setBeepEnabled(true)
        integrator.setBarcodeImageEnabled(false)
        
        // Custom scan activity with preview
        val scanIntent = integrator.createScanIntent()
        startActivityForResult(scanIntent, 103) // Custom request code
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        // Debug logging for Activity Result
        val serviceStatus = if (hidService != null) "Bound" else "Null"
        val initStatus = if (hidService?.isInitialized == true) "Init" else "Not Init"
        Log.d(TAG, "onActivityResult: req=$requestCode, res=$resultCode, Service=$serviceStatus, Init=$initStatus")
        
        if (requestCode == FILE_PICKER_REQUEST_CODE) {
            if (resultCode == RESULT_OK) {
                data?.data?.let { uri ->
                    try {
                        contentResolver.openInputStream(uri)?.use { inputStream ->
                            val json = inputStream.bufferedReader().use { it.readText() }
                            parseAndPreviewScript(json)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Read file failed", e)
                        Toast.makeText(this, "读取文件失败: ${e.message}", Toast.LENGTH_SHORT).show()
                        tvLogs.append("\n读取文件失败: ${e.message}")
                    }
                }
            } else {
                 Log.d(TAG, "File picker cancelled or failed")
            }
            // Check connection status after coming back
            if (hidService?.isInitialized == true) {
                 // Trigger status update
                 hidService?.onStatusChanged?.invoke(tvStatus.text.toString())
            }
            return
        }

        if (requestCode == 103) { // Custom scan request code
            val result = IntentIntegrator.parseActivityResult(resultCode, data)
            if (result != null) {
                if (result.contents == null) {
                    Toast.makeText(this, "取消扫描", Toast.LENGTH_SHORT).show()
                } else {
                    // Show preview dialog
                    showScriptPreviewDialog(result.contents)
                }
            } else {
                super.onActivityResult(requestCode, resultCode, data)
            }
            return
        }

        super.onActivityResult(requestCode, resultCode, data)
    }

    private fun showScriptPreviewDialog(jsonContent: String) {
        try {
            val gson = Gson()
            val script = gson.fromJson(jsonContent, Script::class.java)
            
            // Format preview text
            val previewText = buildString {
                appendLine("循环次数: ${if (script.loopCount == 0) "无限" else script.loopCount.toString()}")
                appendLine("动作数量: ${script.actions.size}")
                appendLine()
                
                // Show first few actions
                val actionCount = minOf(5, script.actions.size)
                appendLine("前 $actionCount 个动作:")
                for (i in 0 until actionCount) {
                    val action = script.actions[i]
                    when {
                        action.Wait != null -> appendLine("  等待: ${action.Wait.secs}秒")
                        action.MouseDown != null -> appendLine("  鼠标按下: ${action.MouseDown}")
                        action.MouseUp != null -> appendLine("  鼠标释放: ${action.MouseUp}")
                        action.KeyDown != null -> appendLine("  按键按下: ${action.KeyDown}")
                        action.KeyUp != null -> appendLine("  按键释放: ${action.KeyUp}")
                        action.MouseMove != null -> appendLine("  鼠标移动: (${action.MouseMove.x}, ${action.MouseMove.y})")
                    }
                }
                
                if (script.actions.size > actionCount) {
                    appendLine("  ... 还有 ${script.actions.size - actionCount} 个动作")
                }
            }
            
            AlertDialog.Builder(this)
                .setTitle("脚本预览")
                .setMessage(previewText)
                .setPositiveButton("加载") { _, _ ->
                    parseAndPreviewScript(jsonContent)
                }
                .setNegativeButton("取消", null)
                .show()
                
        } catch (e: Exception) {
            Log.e(TAG, "JSON Parse Error", e)
            Toast.makeText(this, "脚本解析失败: ${e.message}", Toast.LENGTH_LONG).show()
            tvStatus.text = "解析错误"
            tvLogs.append("\n解析错误: ${e.message}")
        }
    }

    private fun parseAndPreviewScript(json: String) {
        try {
            val gson = Gson()
            val script = gson.fromJson(json, Script::class.java)
            
            loadedScript = script
            
            // Show preview in card
            val previewText = buildString {
                appendLine("循环: ${if (script.loopCount == 0) "无限" else script.loopCount}")
                appendLine("动作: ${script.actions.size} 个")
                val actionTypes = script.actions.groupBy { 
                    when {
                        it.Wait != null -> "等待"
                        it.MouseDown != null || it.MouseUp != null -> "鼠标"
                        it.KeyDown != null || it.KeyUp != null -> "键盘"
                        it.MouseMove != null -> "移动"
                        else -> "其他"
                    }
                }
                actionTypes.forEach { (type, actions) ->
                    appendLine("$type: ${actions.size}")
                }
            }
            
            // Reset log list and show summary initially
            actionLogList.clear()
            tvScriptPreview.text = previewText
            scriptSummary = previewText.toString()
            cardScriptPreview.visibility = View.VISIBLE
            
            Toast.makeText(this, "脚本加载成功", Toast.LENGTH_SHORT).show()
            tvLogs.append("\n脚本已加载")
            
            hasRunScript = false
            updateButtonStates()
            
        } catch (e: Exception) {
            Log.e(TAG, "JSON Parse Error", e)
            Toast.makeText(this, "脚本解析失败: ${e.message}", Toast.LENGTH_LONG).show()
            tvStatus.text = "解析错误"
            tvLogs.append("\n解析错误: ${e.message}")
            cardScriptPreview.visibility = View.GONE
        }
    }

    @SuppressLint("MissingPermission")
    private fun updateDeviceName() {
        if (bluetoothAdapter?.isEnabled == true) {
            tvDeviceName.text = "本机蓝牙: ${bluetoothAdapter?.name ?: "未知"}"
        } else {
            tvDeviceName.text = "本机蓝牙: 蓝牙未开启"
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestDiscoverable() {
        if (bluetoothAdapter?.isEnabled == false) {
            Toast.makeText(this, "请先开启蓝牙", Toast.LENGTH_SHORT).show()
            return
        }
        val discoverableIntent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
            putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 60)
        }
        startActivityForResult(discoverableIntent, DISCOVERABLE_REQUEST_CODE)
    }
    
    @SuppressLint("MissingPermission")
    private fun showDeviceSelectionDialog() {
        val service = hidService ?: return
        val bondedDevices = service.getBondedDevices()?.toList() ?: emptyList()
        
        if (bondedDevices.isEmpty()) {
            Toast.makeText(this, "没有已配对的设备", Toast.LENGTH_SHORT).show()
            return
        }
        
        val deviceNames = bondedDevices.map { "${it.name} (${it.address})" }.toTypedArray()
        
        AlertDialog.Builder(this)
            .setTitle("选择要连接的设备")
            .setItems(deviceNames) { _, which ->
                val selectedDevice = bondedDevices[which]
                service.connectDevice(selectedDevice)
            }
            .setNegativeButton("取消", null)
            .show()
    }
    
    private fun hasBluetoothPermissions(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return false
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED) return false
        } else {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH) != PackageManager.PERMISSION_GRANTED) return false
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_ADMIN) != PackageManager.PERMISSION_GRANTED) return false
        }
        return true
    }

    private fun checkPermissionsAndInit() {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
            permissions.add(Manifest.permission.BLUETOOTH_ADVERTISE)
        } else {
            permissions.add(Manifest.permission.BLUETOOTH)
            permissions.add(Manifest.permission.BLUETOOTH_ADMIN)
        }
        permissions.add(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val missing = permissions.filter {
            ActivityCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), PERMISSION_REQUEST_CODE)
        } else {
            hidService?.initHidProfile()
            updateDeviceName()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (hasBluetoothPermissions()) {
                hidService?.initHidProfile()
                updateDeviceName()
            } else {
                Toast.makeText(this, "需要蓝牙权限", Toast.LENGTH_SHORT).show()
            }
        }
    }
}