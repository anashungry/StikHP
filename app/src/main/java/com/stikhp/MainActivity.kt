package com.stikhp

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class ControlType { BUTTON, DPAD, ANALOG }

data class ControlDef(
    val id: String,
    val label: String,
    val type: ControlType,
    var x: Float,
    var y: Float,
    var size: Float,
    var visible: Boolean = true,
    val buttonBit: Int = -1,
    val analogIndex: Int = -1,
    val triggerIndex: Int = -1,
    val wide: Boolean = false
)

fun defaultControls(): MutableList<ControlDef> = mutableListOf(
    ControlDef("lt", "LT", ControlType.BUTTON, 0.185f, 0.15f, 0.12f, buttonBit = 10, triggerIndex = 0, wide = true),
    ControlDef("lb", "LB", ControlType.BUTTON, 0.07f, 0.15f, 0.12f, buttonBit = 4, wide = true),
    ControlDef("rt", "RT", ControlType.BUTTON, 0.815f, 0.15f, 0.12f, buttonBit = 11, triggerIndex = 1, wide = true),
    ControlDef("rb", "RB", ControlType.BUTTON, 0.93f, 0.15f, 0.12f, buttonBit = 5, wide = true),
    ControlDef("back", "BACK", ControlType.BUTTON, 0.43f, 0.16f, 0.09f, buttonBit = 6, wide = true),
    ControlDef("start", "START", ControlType.BUTTON, 0.57f, 0.16f, 0.09f, buttonBit = 7, wide = true),
    ControlDef("dpad", "DPAD", ControlType.DPAD, 0.14f, 0.62f, 0.36f),
    ControlDef("lanalog", "L", ControlType.ANALOG, 0.32f, 0.79f, 0.30f, analogIndex = 0),
    ControlDef("ranalog", "R", ControlType.ANALOG, 0.68f, 0.79f, 0.30f, analogIndex = 1),
    ControlDef("l3", "L3", ControlType.BUTTON, 0.32f, 0.54f, 0.085f, buttonBit = 8, wide = true),
    ControlDef("r3", "R3", ControlType.BUTTON, 0.68f, 0.54f, 0.085f, buttonBit = 9, wide = true),
    ControlDef("y", "Y", ControlType.BUTTON, 0.865f, 0.38f, 0.15f, buttonBit = 3),
    ControlDef("x", "X", ControlType.BUTTON, 0.79f, 0.55f, 0.15f, buttonBit = 2),
    ControlDef("b", "B", ControlType.BUTTON, 0.94f, 0.55f, 0.15f, buttonBit = 1),
    ControlDef("a", "A", ControlType.BUTTON, 0.865f, 0.72f, 0.15f, buttonBit = 0)
)

class GamepadState {
    var buttons: Int = 0
    var hat: Int = 8
    val axes = IntArray(4)
    val triggers = IntArray(2)

    fun toReport(): ByteArray {
        synchronized(this) {
            return byteArrayOf(
                (buttons and 0xFF).toByte(),
                ((buttons shr 8) and 0xFF).toByte(),
                hat.toByte(),
                axes[0].toByte(),
                axes[1].toByte(),
                axes[2].toByte(),
                axes[3].toByte(),
                triggers[0].toByte(),
                triggers[1].toByte()
            )
        }
    }
}

class GamepadView(
    context: Context,
    private val state: GamepadState,
    private val onChanged: () -> Unit,
    private val onSaveLayout: () -> Unit
) : View(context) {
    var controls: MutableList<ControlDef> = defaultControls()
    var editMode: Boolean = false
    var selectedId: String? = null

    private val pointerControl = mutableMapOf<Int, String>()
    private val analogKnob = mutableMapOf<String, Pair<Float, Float>>()
    private var dragId: String? = null
    private var dragDx: Float = 0f
    private var dragDy: Float = 0f

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    fun selectedControl(): ControlDef? = controls.firstOrNull { it.id == selectedId }

    fun resetLayout() {
        controls = defaultControls()
        selectedId = null
        clearInput()
        onSaveLayout()
        invalidate()
    }

    fun clearInput() {
        pointerControl.clear()
        analogKnob.clear()
        synchronized(state) {
            state.buttons = 0
            state.hat = 8
            state.axes.fill(0)
            state.triggers.fill(0)
        }
        invalidate()
        onChanged()
    }

    private fun radiusOf(c: ControlDef): Float = c.size * minOf(width, height) / 2f

    private fun hitTest(c: ControlDef, px: Float, py: Float, scale: Float): Boolean {
        val cx = c.x * width
        val cy = c.y * height
        val r = radiusOf(c) * scale
        return if (c.wide) {
            abs(px - cx) <= r * 1.65f && abs(py - cy) <= r * 0.85f
        } else {
            val dx = px - cx
            val dy = py - cy
            sqrt(dx * dx + dy * dy) <= r
        }
    }

    private fun findControl(px: Float, py: Float, includeHidden: Boolean, scale: Float): ControlDef? {
        return controls
            .filter { includeHidden || it.visible }
            .sortedBy { it.size }
            .firstOrNull { hitTest(it, px, py, scale) }
    }

    private fun updateControl(c: ControlDef, px: Float, py: Float) {
        val cx = c.x * width
        val cy = c.y * height
        val r = radiusOf(c).coerceAtLeast(1f)
        when (c.type) {
            ControlType.ANALOG -> {
                var dx = (px - cx) / r
                var dy = (py - cy) / r
                val mag = sqrt(dx * dx + dy * dy)
                if (mag > 1f) {
                    dx /= mag
                    dy /= mag
                }
                if (sqrt(dx * dx + dy * dy) < 0.08f) {
                    dx = 0f
                    dy = 0f
                }
                analogKnob[c.id] = Pair(dx, dy)
                synchronized(state) {
                    if (c.analogIndex == 0) {
                        state.axes[0] = (dx * 127f).roundToInt()
                        state.axes[1] = (dy * 127f).roundToInt()
                    } else {
                        state.axes[2] = (dx * 127f).roundToInt()
                        state.axes[3] = (dy * 127f).roundToInt()
                    }
                }
            }
            ControlType.DPAD -> {
                val dx = px - cx
                val dy = py - cy
                val mag = sqrt(dx * dx + dy * dy)
                synchronized(state) {
                    state.hat = if (mag < r * 0.22f) {
                        8
                    } else {
                        var deg = Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble()))
                        if (deg < 0) deg += 360.0
                        ((deg / 45.0).roundToInt()) % 8
                    }
                }
            }
            ControlType.BUTTON -> Unit
        }
    }

    private fun recomputeButtons() {
        var mask = 0
        val trig = IntArray(2)
        val activeIds = pointerControl.values.toSet()
        for (id in activeIds) {
            val c = controls.firstOrNull { it.id == id } ?: continue
            if (c.buttonBit >= 0) mask = mask or (1 shl c.buttonBit)
            if (c.triggerIndex >= 0) trig[c.triggerIndex] = 255
        }
        synchronized(state) {
            state.buttons = mask
            state.triggers[0] = trig[0]
            state.triggers[1] = trig[1]
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width == 0 || height == 0) return true
        if (editMode) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val c = findControl(event.x, event.y, true, 1.35f)
                    selectedId = c?.id
                    dragId = c?.id
                    if (c != null) {
                        dragDx = c.x - event.x / width
                        dragDy = c.y - event.y / height
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    val c = controls.firstOrNull { it.id == dragId }
                    if (c != null) {
                        c.x = (event.x / width + dragDx).coerceIn(0.03f, 0.97f)
                        c.y = (event.y / height + dragDy).coerceIn(0.05f, 0.95f)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragId = null
                    onSaveLayout()
                }
            }
            invalidate()
            return true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                val px = event.getX(idx)
                val py = event.getY(idx)
                val c = findControl(px, py, false, 1.15f)
                if (c != null) {
                    pointerControl[pid] = c.id
                    updateControl(c, px, py)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val cid = pointerControl[pid] ?: continue
                    val c = controls.firstOrNull { it.id == cid } ?: continue
                    updateControl(c, event.getX(i), event.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                val cid = pointerControl.remove(pid)
                val c = controls.firstOrNull { it.id == cid }
                if (c != null) {
                    if (c.type == ControlType.ANALOG) {
                        analogKnob.remove(c.id)
                        synchronized(state) {
                            if (c.analogIndex == 0) {
                                state.axes[0] = 0
                                state.axes[1] = 0
                            } else {
                                state.axes[2] = 0
                                state.axes[3] = 0
                            }
                        }
                    }
                    if (c.type == ControlType.DPAD) {
                        synchronized(state) { state.hat = 8 }
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                clearInput()
                return true
            }
        }
        recomputeButtons()
        invalidate()
        onChanged()
        return true
    }

    private fun drawText(canvas: Canvas, text: String, cx: Float, cy: Float, size: Float) {
        textPaint.textSize = size
        val fm = textPaint.fontMetrics
        canvas.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(16, 20, 24))
        val activeIds = pointerControl.values.toSet()
        for (c in controls) {
            if (!c.visible && !editMode) continue
            val cx = c.x * width
            val cy = c.y * height
            val r = radiusOf(c)
            val pressed = activeIds.contains(c.id)
            val alpha = if (!c.visible) 70 else 235

            fillPaint.style = Paint.Style.FILL
            fillPaint.alpha = alpha
            fillPaint.color = if (pressed) Color.rgb(230, 126, 34) else Color.rgb(45, 55, 65)
            strokePaint.alpha = alpha
            strokePaint.color = if (editMode && c.id == selectedId) Color.YELLOW else Color.rgb(170, 185, 200)
            strokePaint.strokeWidth = if (editMode && c.id == selectedId) 5f else 2.5f
            textPaint.alpha = alpha

            when (c.type) {
                ControlType.DPAD -> {
                    canvas.drawCircle(cx, cy, r, fillPaint)
                    canvas.drawCircle(cx, cy, r, strokePaint)
                    drawText(canvas, "▲", cx, cy - r * 0.55f, r * 0.42f)
                    drawText(canvas, "▼", cx, cy + r * 0.58f, r * 0.42f)
                    drawText(canvas, "◀", cx - r * 0.58f, cy, r * 0.42f)
                    drawText(canvas, "▶", cx + r * 0.58f, cy, r * 0.42f)
                }
                ControlType.ANALOG -> {
                    canvas.drawCircle(cx, cy, r, fillPaint)
                    canvas.drawCircle(cx, cy, r, strokePaint)
                    val knob = analogKnob[c.id] ?: Pair(0f, 0f)
                    val kx = cx + knob.first * r * 0.52f
                    val ky = cy + knob.second * r * 0.52f
                    fillPaint.color = if (pressed) Color.rgb(230, 126, 34) else Color.rgb(80, 95, 110)
                    canvas.drawCircle(kx, ky, r * 0.48f, fillPaint)
                    canvas.drawCircle(kx, ky, r * 0.48f, strokePaint)
                    drawText(canvas, c.label, kx, ky, r * 0.45f)
                }
                ControlType.BUTTON -> {
                    if (c.wide) {
                        canvas.drawRoundRect(cx - r * 1.65f, cy - r * 0.8f, cx + r * 1.65f, cy + r * 0.8f, r * 0.45f, r * 0.45f, fillPaint)
                        canvas.drawRoundRect(cx - r * 1.65f, cy - r * 0.8f, cx + r * 1.65f, cy + r * 0.8f, r * 0.45f, r * 0.45f, strokePaint)
                        drawText(canvas, c.label, cx, cy, r * 0.62f)
                    } else {
                        canvas.drawCircle(cx, cy, r, fillPaint)
                        canvas.drawCircle(cx, cy, r, strokePaint)
                        drawText(canvas, c.label, cx, cy, r * 0.85f)
                    }
                }
            }
            if (!c.visible && editMode) {
                strokePaint.color = Color.RED
                strokePaint.strokeWidth = 4f
                canvas.drawLine(cx - r * 0.6f, cy - r * 0.6f, cx + r * 0.6f, cy + r * 0.6f, strokePaint)
                canvas.drawLine(cx + r * 0.6f, cy - r * 0.6f, cx - r * 0.6f, cy + r * 0.6f, strokePaint)
            }
        }
        textPaint.alpha = 255
    }
}

class MainActivity : Activity() {
    private val state = GamepadState()
    private lateinit var prefs: SharedPreferences
    private lateinit var gamepadView: GamepadView
    private lateinit var statusText: TextView
    private lateinit var ipEdit: EditText
    private lateinit var btnBt: Button
    private lateinit var btnWifi: Button
    private lateinit var editBar: LinearLayout

    private var mode: String = "BT"
    private val handler = Handler(Looper.getMainLooper())
    private val udpExecutor = Executors.newSingleThreadExecutor()
    private val btExecutor = Executors.newSingleThreadExecutor()
    private var lastReport: ByteArray? = null
    private var lastSendAt: Long = 0L

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var hidDevice: BluetoothHidDevice? = null
    private var hidConnectedDevice: BluetoothDevice? = null
    private var hidRegistered: Boolean = false

    @Volatile private var wifiConnected: Boolean = false
    @Volatile private var wifiTarget: InetAddress? = null
    private var udpSocket: DatagramSocket? = null

    private val senderRunnable = object : Runnable {
        override fun run() {
            sendState()
            handler.postDelayed(this, 33L)
        }
    }

    private val hidDescriptor: ByteArray = intArrayOf(
        0x05, 0x01, 0x09, 0x05, 0xA1, 0x01, 0x85, 0x01,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00,
        0x25, 0x01, 0x75, 0x01, 0x95, 0x10, 0x81, 0x02,
        0x05, 0x01, 0x09, 0x39, 0x15, 0x00, 0x25, 0x07,
        0x35, 0x00, 0x46, 0x3B, 0x01, 0x65, 0x14, 0x75,
        0x04, 0x95, 0x01, 0x81, 0x42, 0x75, 0x04, 0x95,
        0x01, 0x81, 0x01, 0x65, 0x00,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x32,
        0x09, 0x35, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08,
        0x95, 0x04, 0x81, 0x02,
        0x09, 0x33, 0x09, 0x34, 0x15, 0x00, 0x26, 0xFF,
        0x00, 0x75, 0x08, 0x95, 0x02, 0x81, 0x02, 0xC0
    ).map { it.toByte() }.toByteArray()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun setStatus(text: String) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (::statusText.isInitialized) statusText.text = text
        } else {
            runOnUiThread { if (::statusText.isInitialized) statusText.text = text }
        }
    }

    private fun makeButton(text: String, action: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.isAllCaps = false
        b.textSize = 13f
        b.setOnClickListener { action() }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(dp(3), dp(2), dp(3), dp(2))
        b.layoutParams = lp
        return b
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = getSharedPreferences("stikhp", Context.MODE_PRIVATE)
        mode = prefs.getString("mode", "BT") ?: "BT"

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.rgb(16, 20, 24))

        val topBar = LinearLayout(this)
        topBar.orientation = LinearLayout.HORIZONTAL
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.setPadding(dp(6), dp(2), dp(6), dp(0))

        btnBt = makeButton("Bluetooth") { setMode("BT") }
        btnWifi = makeButton("WiFi") { setMode("WIFI") }
        ipEdit = EditText(this)
        ipEdit.hint = "IP PC"
        ipEdit.setText(prefs.getString("ip", ""))
        ipEdit.setSingleLine(true)
        ipEdit.textSize = 14f
        ipEdit.setTextColor(Color.WHITE)
        ipEdit.setHintTextColor(Color.GRAY)
        val ipLp = LinearLayout.LayoutParams(dp(135), LinearLayout.LayoutParams.WRAP_CONTENT)
        ipLp.setMargins(dp(3), dp(2), dp(3), dp(2))
        ipEdit.layoutParams = ipLp

        val btnConnect = makeButton("Sambung") {
            if (mode == "BT") setupBluetooth() else connectWifi()
        }
        val btnEdit = makeButton("Edit") { setEditMode(true) }

        topBar.addView(btnBt)
        topBar.addView(btnWifi)
        topBar.addView(ipEdit)
        topBar.addView(btnConnect)
        topBar.addView(btnEdit)

        editBar = LinearLayout(this)
        editBar.orientation = LinearLayout.HORIZONTAL
        editBar.gravity = Gravity.CENTER_VERTICAL
        editBar.setPadding(dp(6), 0, dp(6), 0)
        editBar.visibility = View.GONE
        editBar.addView(makeButton("Ukuran -") { resizeSelected(-0.015f) })
        editBar.addView(makeButton("Ukuran +") { resizeSelected(0.015f) })
        editBar.addView(makeButton("Sembunyi / Tampil") { toggleSelectedVisible() })
        editBar.addView(makeButton("Reset") {
            gamepadView.resetLayout()
            setStatus("Layout direset")
        })
        editBar.addView(makeButton("Selesai") { setEditMode(false) })

        statusText = TextView(this)
        statusText.setTextColor(Color.rgb(200, 215, 225))
        statusText.textSize = 13f
        statusText.setPadding(dp(10), dp(1), dp(10), dp(3))
        statusText.setSingleLine(true)

        gamepadView = GamepadView(this, state, { sendState() }, { saveLayout() })
        val gameLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        )
        gamepadView.layoutParams = gameLp

        root.addView(topBar)
        root.addView(editBar)
        root.addView(statusText)
        root.addView(gamepadView)
        setContentView(root)

        loadLayout()
        setMode(mode)
        handler.post(senderRunnable)
    }

    private fun setMode(newMode: String) {
        mode = newMode
        prefs.edit().putString("mode", mode).apply()
        btnBt.alpha = if (mode == "BT") 1f else 0.55f
        btnWifi.alpha = if (mode == "WIFI") 1f else 0.55f
        ipEdit.visibility = if (mode == "WIFI") View.VISIBLE else View.GONE
        lastReport = null
        if (mode == "BT") {
            setStatus("Mode Bluetooth: tekan Sambung, lalu pairing dari PC")
        } else {
            setStatus("Mode WiFi: jalankan server di PC, isi IP PC, tekan Sambung")
        }
    }

    private fun setEditMode(on: Boolean) {
        gamepadView.clearInput()
        gamepadView.editMode = on
        editBar.visibility = if (on) View.VISIBLE else View.GONE
        if (on) {
            setStatus("Mode Edit: geser tombol, tap tombol untuk pilih")
        } else {
            saveLayout()
            setStatus("Layout tersimpan")
        }
        gamepadView.invalidate()
    }

    private fun resizeSelected(delta: Float) {
        val c = gamepadView.selectedControl()
        if (c == null) {
            setStatus("Tap tombol dulu")
            return
        }
        c.size = (c.size + delta).coerceIn(0.06f, 0.48f)
        saveLayout()
        gamepadView.invalidate()
    }

    private fun toggleSelectedVisible() {
        val c = gamepadView.selectedControl()
        if (c == null) {
            setStatus("Tap tombol dulu")
            return
        }
        c.visible = !c.visible
        saveLayout()
        gamepadView.invalidate()
        setStatus(if (c.visible) c.label + " ditampilkan" else c.label + " disembunyikan")
    }

    private fun saveLayout() {
        if (!::gamepadView.isInitialized) return
        val text = gamepadView.controls.joinToString(";") { c ->
            c.id + "," + c.x + "," + c.y + "," + c.size + "," + if (c.visible) "1" else "0"
        }
        prefs.edit().putString("layout_v1", text).apply()
    }

    private fun loadLayout() {
        val text = prefs.getString("layout_v1", null) ?: return
        try {
            val map = gamepadView.controls.associateBy { it.id }
            for (part in text.split(";")) {
                val f = part.split(",")
                if (f.size != 5) continue
                val c = map[f[0]] ?: continue
                c.x = f[1].toFloat()
                c.y = f[2].toFloat()
                c.size = f[3].toFloat()
                c.visible = f[4] == "1"
            }
        } catch (e: Exception) {
            setStatus("Layout lama gagal dibaca, pakai default")
        }
    }

    private fun sendState() {
        if (mode == "BT" && hidConnectedDevice == null) return
        if (mode == "WIFI" && !wifiConnected) return
        val report = state.toReport()
        val now = System.currentTimeMillis()
        val last = lastReport
        if (last != null && report.contentEquals(last) && now - lastSendAt < 120L) return
        lastReport = report.copyOf()
        lastSendAt = now
        if (mode == "BT") {
            val hid = hidDevice
            val dev = hidConnectedDevice
            if (hid != null && dev != null) {
                try {
                    hid.sendReport(dev, 1, report)
                } catch (e: Exception) {
                    setStatus("Bluetooth gagal kirim: " + e.message)
                }
            }
        } else {
            val target = wifiTarget
            if (target != null) {
                udpExecutor.execute {
                    try {
                        if (udpSocket == null) udpSocket = DatagramSocket()
                        val packet = DatagramPacket(report, report.size, target, 9876)
                        udpSocket?.send(packet)
                    } catch (e: Exception) {
                        wifiConnected = false
                        setStatus("WiFi putus: " + e.message)
                    }
                }
            }
        }
    }

    private fun connectWifi() {
        val ip = ipEdit.text.toString().trim()
        if (!ip.contains(".")) {
            setStatus("Isi IP PC dulu, contoh 192.168.1.10")
            return
        }
        prefs.edit().putString("ip", ip).apply()
        setStatus("Menyambung WiFi ke " + ip + " ...")
        udpExecutor.execute {
            try {
                if (udpSocket == null) udpSocket = DatagramSocket()
                wifiTarget = InetAddress.getByName(ip)
                wifiConnected = true
                lastReport = null
                setStatus("WiFi aktif ke " + ip + ":9876, pastikan server PC jalan")
            } catch (e: Exception) {
                wifiConnected = false
                setStatus("WiFi gagal: " + e.message)
            }
        }
    }

    private fun hasBtPermissions(): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        return checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(android.Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
    }

    private fun setupBluetooth() {
        try {
            if (Build.VERSION.SDK_INT < 28) {
                setStatus("Bluetooth HID butuh Android 9 ke atas, pakai WiFi")
                return
            }
            if (!hasBtPermissions()) {
                requestPermissions(
                    arrayOf(
                        android.Manifest.permission.BLUETOOTH_CONNECT,
                        android.Manifest.permission.BLUETOOTH_ADVERTISE
                    ), 10
                )
                setStatus("Izinkan Bluetooth, lalu tekan Sambung lagi")
                return
            }
            val manager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            bluetoothAdapter = manager?.adapter
            val adapter = bluetoothAdapter
            if (adapter == null) {
                setStatus("HP tidak ada Bluetooth, pakai WiFi")
                return
            }
            if (!adapter.isEnabled) {
                startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                setStatus("Nyalakan Bluetooth, lalu tekan Sambung lagi")
                return
            }
            try {
                val discoverable = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                discoverable.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180)
                startActivity(discoverable)
            } catch (e: Exception) {
                // Abaikan, pairing tetap bisa dicoba dari pengaturan.
            }
            if (hidDevice != null && hidRegistered) {
                checkExistingBtConnection()
                return
            }
            if (hidDevice != null) {
                registerHid()
                return
            }
            setStatus("Menyiapkan Bluetooth HID ...")
            val ok = adapter.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    if (profile == BluetoothProfile.HID_DEVICE) {
                        hidDevice = proxy as BluetoothHidDevice
                        registerHid()
                    }
                }
                override fun onServiceDisconnected(profile: Int) {
                    if (profile == BluetoothProfile.HID_DEVICE) {
                        hidDevice = null
                        hidConnectedDevice = null
                        hidRegistered = false
                    }
                }
            }, BluetoothProfile.HID_DEVICE)
            if (!ok) {
                setStatus("HP tidak support Bluetooth HID, pakai mode WiFi")
            }
        } catch (e: Exception) {
            setStatus("Bluetooth gagal: " + e.message + ", coba WiFi")
        }
    }

    private fun registerHid() {
        val hid = hidDevice ?: return
        try {
            val sdp = BluetoothHidDeviceAppSdpSettings(
                "StikHP",
                "StikHP Gamepad",
                "StikHP",
                BluetoothHidDevice.SUBCLASS2_GAMEPAD,
                hidDescriptor
            )
            val qos = BluetoothHidDeviceAppQosSettings(
                BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
                800, 9, 0, 11250, 11250
            )
            val callback = object : BluetoothHidDevice.Callback() {
                override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
                    hidRegistered = registered
                    if (registered) {
                        setStatus("Bluetooth siap. Pairing dari PC, cari nama StikHP")
                        if (pluggedDevice != null) {
                            try {
                                hidDevice?.connect(pluggedDevice)
                            } catch (e: Exception) {
                                // Tunggu PC yang menyambung.
                            }
                        }
                        checkExistingBtConnection()
                    } else {
                        setStatus("HP menolak HID. Kemungkinan tidak support, pakai WiFi")
                    }
                }

                override fun onConnectionStateChanged(device: BluetoothDevice, stateValue: Int) {
                    if (stateValue == BluetoothProfile.STATE_CONNECTED) {
                        hidConnectedDevice = device
                        lastReport = null
                        setStatus("Bluetooth terhubung ke PC")
                    } else if (stateValue == BluetoothProfile.STATE_DISCONNECTED) {
                        if (hidConnectedDevice == device) hidConnectedDevice = null
                        setStatus("Bluetooth putus. Pairing / sambung lagi dari PC")
                    }
                }

                override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
                    try {
                        hidDevice?.replyReport(device, type, id, state.toReport())
                    } catch (e: Exception) {
                        // Abaikan.
                    }
                }
            }
            val ok = hid.registerApp(sdp, qos, qos, btExecutor, callback)
            if (!ok) {
                setStatus("Daftar HID gagal. HP mungkin tidak support, pakai WiFi")
            }
        } catch (e: Exception) {
            setStatus("Daftar HID gagal: " + e.message)
        }
    }

    private fun checkExistingBtConnection() {
        try {
            val devices = hidDevice?.connectedDevices
            if (!devices.isNullOrEmpty()) {
                hidConnectedDevice = devices[0]
                lastReport = null
                setStatus("Bluetooth terhubung ke PC")
            } else {
                setStatus("Bluetooth siap. Pairing dari PC, cari nama StikHP")
            }
        } catch (e: Exception) {
            setStatus("Bluetooth siap. Pairing dari PC, cari nama StikHP")
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 10) {
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                setStatus("Izin oke, tekan Sambung lagi")
            } else {
                setStatus("Izin Bluetooth ditolak, pakai WiFi atau izinkan manual")
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(senderRunnable)
        try {
            hidDevice?.unregisterApp()
        } catch (e: Exception) {
        }
        try {
            val hid = hidDevice
            if (hid != null) bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
        } catch (e: Exception) {
        }
        try {
            udpSocket?.close()
        } catch (e: Exception) {
        }
        udpExecutor.shutdown()
        btExecutor.shutdown()
        super.onDestroy()
    }
}
