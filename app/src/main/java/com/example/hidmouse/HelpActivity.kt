package com.example.hidmouse

import android.os.Bundle
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity

class HelpActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_help)

        val webView = findViewById<WebView>(R.id.webView)
        val htmlContent = getHelpContent()
        webView.loadDataWithBaseURL(null, htmlContent, "text/html", "utf-8", null)
    }

    private fun getHelpContent(): String {
        return """
            <html>
            <head>
            <style>
                body { font-family: sans-serif; padding: 16px; line-height: 1.6; color: #333; }
                h1 { font-size: 24px; color: #000; border-bottom: 2px solid #eee; padding-bottom: 10px; }
                h2 { font-size: 20px; color: #00574B; margin-top: 24px; border-bottom: 1px solid #eee; padding-bottom: 6px; }
                h3 { font-size: 16px; color: #444; margin-top: 16px; font-weight: bold; }
                code { background-color: #f5f5f5; padding: 2px 4px; border-radius: 4px; font-family: monospace; color: #d63384; }
                pre { background-color: #f5f5f5; padding: 12px; border-radius: 4px; overflow-x: auto; font-family: monospace; border: 1px solid #ddd; }
                ul { padding-left: 20px; }
                li { margin-bottom: 4px; }
            </style>
            </head>
            <body>
                <h1>脚本参数说明 (Script Parameter Guide)</h1>

                <h2>1. 脚本结构 (Structure)</h2>
                <p>一个完整的脚本是一个 JSON 对象：</p>
                <pre>
{
  "loop_count": 1,        // 循环次数，0 = 无限
  "actions": [            // 动作列表
    { ... },
    { ... }
  ]
}
                </pre>

                <h2>2. 动作类型 (Actions)</h2>

                <h3>2.1 鼠标移动 (MouseMove)</h3>
                <p>移动到绝对坐标 (以脚本开始时的位置为原点)。</p>
                <pre>
{
  "MouseMove": {
    "x": 100.0,
    "y": 200.0
  }
}
                </pre>

                <h3>2.2 鼠标点击 (MouseDown/Up)</h3>
                <pre>
// 按下
{ "MouseDown": "Left" }   // "Left" or "Right"

// 抬起
{ "MouseUp": "Left" }
                </pre>

                <h3>2.3 键盘按键 (KeyDown/Up)</h3>
                <pre>
// 按下
{ "KeyDown": "A" }        // 键名

// 抬起
{ "KeyUp": "A" }          // 建议与 KeyDown 成对出现
                </pre>

                <h3>2.4 等待 (Wait)</h3>
                <pre>
{
  "Wait": {
    "secs": 1,          // 秒
    "nanos": 500000000  // 纳秒 (0.5秒)
  }
}
                </pre>

                <h2>3. 支持的键名 (Key Names)</h2>
                <ul>
                    <li><b>字母</b>: "A" - "Z"</li>
                    <li><b>数字</b>: "0" - "9"</li>
                    <li><b>功能键</b>: "F1" - "F10"</li>
                    <li><b>控制键</b>: "Enter", "Esc", "Backspace", "Tab", "Space"</li>
                    <li><b>方向键</b>: "UpArrow", "DownArrow", "LeftArrow", "RightArrow"</li>
                </ul>

                <h2>4. 注意事项</h2>
                <ul>
                    <li><b>输入法</b>: 模拟按键时请确保电脑端处于英文输入法，否则可能触发中文输入框。</li>
                    <li><b>坐标</b>: 第一次运行脚本时，App 会记录当前鼠标位置作为 (0,0) 点。</li>
                </ul>
                
                <br/><br/>
            </body>
            </html>
        """.trimIndent()
    }
}