package com.example.hidmouse

import android.os.Handler
import android.os.Looper
import android.util.Log

class ScriptExecutor(
    private val sendReport: (dx: Int, dy: Int, left: Boolean, right: Boolean) -> Unit,
    private val sendKeyReport: (modifier: Byte, keyCodes: ByteArray) -> Unit,
    private val onStatusUpdate: (String) -> Unit,
    private val onActionProgress: (String) -> Unit, // New callback for detailed action progress
    private val onFinish: () -> Unit
) {
    private var isRunning = false
    private val handler = Handler(Looper.getMainLooper())
    
    // Track button states
    private var leftPressed = false
    private var rightPressed = false
    
    // Track modifier states
    private var currentModifier: Byte = 0
    
    // Track pressed keys (up to 6 for standard HID report)
    private val pressedKeys = mutableSetOf<Byte>()

    fun stop() {
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        postStatus("脚本已停止 (Script Stopped)")
    }

    fun execute(script: Script) {
        if (isRunning) return
        isRunning = true
        
        // Reset state
        leftPressed = false
        rightPressed = false
        currentModifier = 0
        pressedKeys.clear()
        
        Thread {
            try {
                // Initialize virtual coordinates to the first MouseMove point found
                var currentX = 0f
                var currentY = 0f
                var isInitialized = false

                val firstMove = script.actions.firstOrNull { it.MouseMove != null }
                if (firstMove?.MouseMove != null) {
                    currentX = firstMove.MouseMove.x
                    currentY = firstMove.MouseMove.y
                    isInitialized = true
                }

                val loopCount = if (script.loopCount == 0) Int.MAX_VALUE else script.loopCount
                
                for (i in 0 until loopCount) {
                    if (!isRunning) break
                    
                    postStatus("正在运行: 循环 ${i + 1}/$loopCount (Running Loop ${i + 1})")

                    for (action in script.actions) {
                        if (!isRunning) break

                        // Report current action
                        val actionDesc = when {
                            action.MouseMove != null -> "移动 (Move): ${action.MouseMove.x}, ${action.MouseMove.y}"
                            action.MouseDown != null -> "按下 (Down): ${action.MouseDown}"
                            action.MouseUp != null -> "释放 (Up): ${action.MouseUp}"
                            action.KeyDown != null -> "键按 (KeyDn): ${action.KeyDown}"
                            action.KeyUp != null -> "键放 (KeyUp): ${action.KeyUp}"
                            action.Wait != null -> "等待 (Wait): ${action.Wait.secs}s"
                            else -> "未知动作 (Unknown)"
                        }
                        handler.post { onActionProgress(actionDesc) }

                        // Handle MouseMove
                        if (action.MouseMove != null) {
                            val targetX = action.MouseMove.x
                            val targetY = action.MouseMove.y
                            
                            if (!isInitialized) {
                                currentX = targetX
                                currentY = targetY
                                isInitialized = true
                            }

                            val totalDx = (targetX - currentX).toInt()
                            val totalDy = (targetY - currentY).toInt()

                            moveMouseIdeally(totalDx, totalDy)
                            
                            currentX = targetX
                            currentY = targetY
                        }

                        // Handle MouseDown
                        if (action.MouseDown != null) {
                            when (action.MouseDown) {
                                "Left" -> leftPressed = true
                                "Right" -> rightPressed = true
                            }
                            sendReportWrapper(0, 0)
                        }

                        // Handle MouseUp
                        if (action.MouseUp != null) {
                            when (action.MouseUp) {
                                "Left" -> leftPressed = false
                                "Right" -> rightPressed = false
                            }
                            sendReportWrapper(0, 0)
                        }

                        // Handle KeyDown
                        if (action.KeyDown != null) {
                            val code = KeyMap.getCode(action.KeyDown)
                            if (code != null) {
                                when (code.toInt()) {
                                    -1 -> currentModifier = (currentModifier.toInt() or 0x04).toByte() // Alt (Left Alt)
                                    -2 -> currentModifier = (currentModifier.toInt() or 0x02).toByte() // Shift (Left Shift)
                                    -3 -> currentModifier = (currentModifier.toInt() or 0x01).toByte() // Ctrl (Left Ctrl)
                                    -4 -> currentModifier = (currentModifier.toInt() or 0x08).toByte() // Meta (Left GUI)
                                    else -> {
                                        // Regular key - Add to set
                                        if (pressedKeys.size < 6) {
                                            pressedKeys.add(code)
                                            sendKeyReport(currentModifier, pressedKeys.toByteArray())
                                        } else {
                                            Log.w("ScriptExecutor", "Too many keys pressed at once (max 6)")
                                        }
                                    }
                                }
                                // If it was a modifier, we might need to send report if the script expects modifier-only press?
                                // Usually modifiers are applied to subsequent keys. 
                                // But if script has "KeyDown: Alt", "Wait", "KeyUp: Alt", it simulates Alt press.
                                if (code.toInt() < 0) {
                                    sendKeyReport(currentModifier, pressedKeys.toByteArray())
                                }
                            } else {
                                Log.w("ScriptExecutor", "Unknown key: ${action.KeyDown}")
                            }
                        }

                        // Handle KeyUp
                        if (action.KeyUp != null) {
                            val code = KeyMap.getCode(action.KeyUp)
                            if (code != null && code.toInt() < 0) {
                                // Release Modifier
                                when (code.toInt()) {
                                    -1 -> currentModifier = (currentModifier.toInt() and 0x04.inv()).toByte()
                                    -2 -> currentModifier = (currentModifier.toInt() and 0x02.inv()).toByte()
                                    -3 -> currentModifier = (currentModifier.toInt() and 0x01.inv()).toByte()
                                    -4 -> currentModifier = (currentModifier.toInt() and 0x08.inv()).toByte()
                                }
                                sendKeyReport(currentModifier, pressedKeys.toByteArray())
                            } else {
                                // Release Regular Keys
                                if (code != null) {
                                    pressedKeys.remove(code)
                                    sendKeyReport(currentModifier, pressedKeys.toByteArray())
                                }
                            }
                        }
                        
                        // Handle Wait
                        if (action.Wait != null) {
                            val ms = action.Wait.secs * 1000 + action.Wait.nanos / 1_000_000
                            if (ms > 0) {
                                Thread.sleep(ms)
                            }
                        }
                    }
                }
                postStatus("脚本完成 (Script Finished)")
            } catch (e: Exception) {
                Log.e("ScriptExecutor", "Error running script", e)
                postStatus("脚本出错: ${e.message}")
            } finally {
                isRunning = false
                // Ensure buttons are released
                leftPressed = false
                rightPressed = false
                currentModifier = 0
                pressedKeys.clear()
                sendReportWrapper(0, 0)
                sendKeyReport(0, ByteArray(0)) // Release keys
                
                handler.post { onFinish() }
            }
        }.start()
    }

    private fun moveMouseIdeally(totalDx: Int, totalDy: Int) {
        var remainingDx = totalDx
        var remainingDy = totalDy
        
        while (remainingDx != 0 || remainingDy != 0) {
            val stepDx = remainingDx.coerceIn(-127, 127)
            val stepDy = remainingDy.coerceIn(-127, 127)
            
            sendReportWrapper(stepDx, stepDy)
            
            remainingDx -= stepDx
            remainingDy -= stepDy
            
            // Optional: minimal delay to avoid buffer overflow on receiver?
            // Thread.sleep(2) 
        }
    }
    
    private fun sendReportWrapper(dx: Int, dy: Int) {
         sendReport(dx, dy, leftPressed, rightPressed)
    }
    
    private fun postStatus(msg: String) {
        handler.post { onStatusUpdate(msg) }
    }
}