package com.example.hidmouse

import com.google.gson.annotations.SerializedName

data class Script(
    val actions: List<ScriptAction>,
    @SerializedName("loop_count") val loopCount: Int
)

data class ScriptAction(
    val MouseMove: MouseMoveData?,
    val MouseDown: String?, // "Left", "Right", "Middle"
    val MouseUp: String?,   // "Left", "Right", "Middle"
    val KeyDown: String?,   // e.g., "A", "Enter", "Space"
    val KeyUp: String?,     // e.g., "A", "Enter", "Space"
    val Wait: WaitData?
)

data class MouseMoveData(
    val x: Float,
    val y: Float
)

data class WaitData(
    val secs: Long,
    val nanos: Int
)

// Simple mapping from key name to HID Usage ID (Keyboard)
// Ref: USB HID Usage Tables
object KeyMap {
    private val map = mapOf(
        "A" to 0x04, "B" to 0x05, "C" to 0x06, "D" to 0x07, "E" to 0x08, "F" to 0x09,
        "G" to 0x0A, "H" to 0x0B, "I" to 0x0C, "J" to 0x0D, "K" to 0x0E, "L" to 0x0F,
        "M" to 0x10, "N" to 0x11, "O" to 0x12, "P" to 0x13, "Q" to 0x14, "R" to 0x15,
        "S" to 0x16, "T" to 0x17, "U" to 0x18, "V" to 0x19, "W" to 0x1A, "X" to 0x1B,
        "Y" to 0x1C, "Z" to 0x1D,
        "1" to 0x1E, "2" to 0x1F, "3" to 0x20, "4" to 0x21, "5" to 0x22, 
        "6" to 0x23, "7" to 0x24, "8" to 0x25, "9" to 0x26, "0" to 0x27,
        "Enter" to 0x28, "Return" to 0x28, "Esc" to 0x29, "Backspace" to 0x2A, "Tab" to 0x2B, "Space" to 0x2C,
        "F1" to 0x3A, "F2" to 0x3B, "F3" to 0x3C, "F4" to 0x3D, "F5" to 0x3E,
        "F6" to 0x3F, "F7" to 0x40, "F8" to 0x41, "F9" to 0x42, "F10" to 0x43,
        "RightArrow" to 0x4F, "LeftArrow" to 0x50, "DownArrow" to 0x51, "UpArrow" to 0x52,
        
        // Added mappings for script compatibility
        "KeyA" to 0x04, "KeyB" to 0x05, "KeyC" to 0x06, "KeyD" to 0x07, "KeyE" to 0x08, "KeyF" to 0x09,
        "KeyG" to 0x0A, "KeyH" to 0x0B, "KeyI" to 0x0C, "KeyJ" to 0x0D, "KeyK" to 0x0E, "KeyL" to 0x0F,
        "KeyM" to 0x10, "KeyN" to 0x11, "KeyO" to 0x12, "KeyP" to 0x13, "KeyQ" to 0x14, "KeyR" to 0x15,
        "KeyS" to 0x16, "KeyT" to 0x17, "KeyU" to 0x18, "KeyV" to 0x19, "KeyW" to 0x1A, "KeyX" to 0x1B,
        "KeyY" to 0x1C, "KeyZ" to 0x1D,
        
        // Modifier keys handling needs special logic in Executor, but here map to regular keys if possible or ignore
        // Actually Modifiers (Ctrl, Shift, Alt, Meta) are handled in Byte 0 of report, not as Key Codes
        // But for "Alt" key press alone, we might want to map it if we treat it as a key?
        // Standard HID: Left Alt = 0xE2, Right Alt = 0xE6 (These are modifiers)
        // Our current sendKeyReport takes modifier byte and keycode byte.
        // We need to update ScriptExecutor to handle "Alt" string by setting modifier bit.
        "Alt" to -1, // Special marker
        "Shift" to -2,
        "Ctrl" to -3,
        "Meta" to -4
    )
    
    fun getCode(key: String): Byte? {
        return map[key]?.toByte()
    }
}