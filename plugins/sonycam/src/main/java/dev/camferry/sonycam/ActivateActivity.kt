package dev.camferry.sonycam

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class ActivateActivity : Activity() {
    private val pairing by lazy { CameraPairing(applicationContext) }
    private val ink = Color.rgb(24,38,47)
    private val muted = Color.rgb(79,98,109)
    private val teal = Color.rgb(0,103,94)
    private val paper = Color.rgb(236,245,243)
    private lateinit var panel: LinearLayout
    private lateinit var scroll: ScrollView
    private var client: OkHttpClient? = null
    private var waiting = false
    private var generation = 0

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun surface(color: Int) = GradientDrawable().apply {
        cornerRadius = dp(14).toFloat()
        setColor(color)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.setBackgroundDrawable(surface(Color.WHITE))
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22),dp(22),dp(22),dp(12))
        }
        scroll = ScrollView(this).apply { addView(panel) }
        setContentView(scroll)
        window.setLayout(minOf(resources.displayMetrics.widthPixels-dp(32),dp(420)), -2)
        connect()
    }

    private fun add(view: View, gap: Int = 10) {
        panel.addView(view, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(gap) })
    }

    private fun line(value: String, size: Int = 15, color: Int = muted, bold: Boolean = false) {
        add(TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            setLineSpacing(0f,1.15f)
            if (bold) setTypeface(null, Typeface.BOLD)
        }, if (panel.childCount == 0) 0 else 8)
    }

    private fun action(label: String, primary: Boolean = false, click: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 16f
            minHeight = dp(48)
            stateListAnimator = null
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x22000000),
                surface(if (primary) teal else paper), null)
            setTextColor(if (primary) Color.WHITE else teal)
            setOnClickListener { click() }
        }.also { add(it, if (primary) 20 else 8) }
    }

    private fun heading(title: String) {
        panel.removeAllViews()
        scroll.scrollTo(0,0)
        line("SONY  α7S     /     机内同步",13,teal,true)
        line(title,24,ink,true)
    }

    private fun footer() {
        val ids = pairing.savedIds()
        if (ids.isNotEmpty()) action("已配对相机（" + ids.size + "）") {
            val names = ids.map { pairing.alias(it).ifEmpty { "α7S" }+" · "+it.take(8).uppercase() }
            AlertDialog.Builder(this).setTitle("选择机身修改备注")
                .setItems(names.toTypedArray()) { _,i -> rename(ids[i]) }
                .setNegativeButton("返回",null).show()
        }
        action("取消连接") { finish() }.setBackgroundColor(Color.TRANSPARENT)
    }

    private fun rename(id: String) {
        val field = EditText(this).apply {
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(12))
            hint = "例如 主机、备用机"
            setText(pairing.alias(id))
        }
        AlertDialog.Builder(this).setTitle("机身 "+id.take(8).uppercase())
            .setMessage("备注仅保存在这部手机上，清空可恢复默认名称。")
            .setView(field).setPositiveButton("保存") { _,_ -> pairing.rename(id,field.text.toString()) }
            .setNegativeButton("取消",null).show()
    }

    private fun wifi() {
        waiting = true
        startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
    }

    override fun onResume() {
        super.onResume()
        if (waiting) {
            waiting = false
            connect()
        }
    }

    private fun guide(error: Throwable) {
        heading(if (error is IllegalStateException) "连接提示" else "还没找到相机")
        if (error is IllegalStateException) line(error.message.orEmpty(),15,ink)
        line("01   在相机上打开 CamFerry",16,ink,true)
        line("按拨轮中心键查看 Wi-Fi 名称和密码。")
        line("02   手机连接对应的 DIRECT 网络",16,ink,true)
        line("若提示无法上网，选择保持连接。返回此页后会自动检测。")
        line("03   首次配对输入六位访问码",16,ink,true)
        line("添加另一部手机时，在相机上按 Fn。切换机身只需更换 Wi-Fi。")
        val retry = error is IllegalStateException && error.message?.contains("DIRECT") != true
        if (retry) action("重试",true) { connect() }
        action("打开 Wi-Fi 设置",!retry) { wifi() }
        if (!retry) action("已连接，重新检测") { connect() }
        footer()
    }

    private fun connect(code: String? = null, expected: CameraPairing.Body? = null) {
        val attempt = ++generation
        heading(if (expected == null) "正在识别相机…" else "正在验证访问码…")
        add(ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(teal)
        })
        line(expected?.label ?: "请保持机内 CamFerry 运行")
        action("取消连接") { finish() }
        Thread {
            val result = runCatching {
                val http = pairing.client().newBuilder().callTimeout(7,TimeUnit.SECONDS).build()
                client = http
                if (code != null && expected != null) pairing.pair(http,expected,code)
                val body = pairing.hello(http)
                check(expected == null || expected.id == body.id) { "机身已切换，请重新检测" }
                body
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || generation != attempt) return@runOnUiThread
                result.fold({ body ->
                    if (body.paired) {
                        Toast.makeText(this,"已连接 "+body.label+"  ·  手机 "+pairing.phoneLabel(body),Toast.LENGTH_SHORT).show()
                        setResult(RESULT_OK)
                        finish()
                    } else ask(body)
                }, { error ->
                    if (expected != null && error.message?.startsWith("访问码") == true)
                        ask(expected,error.message)
                    else guide(error)
                })
            }
        }.start()
    }

    private fun ask(body: CameraPairing.Body, error: String? = null) {
        heading("配对这部手机")
        line("已识别  "+body.label,17,teal,true)
        line("输入机身显示的六位访问码。配对后下次自动连接，其他手机可继续使用。")
        if (error != null) line(error,14,Color.rgb(170,52,26))
        val field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_DONE
            filters = arrayOf(InputFilter.LengthFilter(6))
            hint = "六位访问码"
            textSize = 22f
            letterSpacing = 0.13f
            gravity = Gravity.CENTER
            minHeight = dp(58)
            background = surface(paper)
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        add(field,16)
        val submit = action("配对并连接",true) {
            val code = field.text.toString()
            if (code.matches(Regex("[0-9]{6}"))) connect(code,body)
            else field.error = "请输入六位数字"
        }
        field.setOnEditorActionListener { _,id,_ ->
            if (id == EditorInfo.IME_ACTION_DONE) submit.performClick() else false
        }
        action("切换相机 Wi-Fi") { wifi() }
        footer()
        field.requestFocus()
    }

    override fun onDestroy() {
        client?.dispatcher?.cancelAll()
        super.onDestroy()
    }
}
