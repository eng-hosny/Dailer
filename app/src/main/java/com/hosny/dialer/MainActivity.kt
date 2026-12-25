package com.hosny.dialer

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telecom.TelecomManager
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import kotlin.math.abs

data class Item(val name: String?, val number: String, val type: Int = 0, val date: Long = 0)

fun isArabic(c: android.content.Context): Boolean {
    val l = c.getSharedPreferences("s", 0).getString("lang", "ar")
    return l == "ar" || (l == "sys" && java.util.Locale.getDefault().language == "ar")
}

class MainActivity : Activity() {
    private var snapshot = ""
    private val tone by lazy { android.media.ToneGenerator(android.media.AudioManager.STREAM_DTMF, 60) }
    private fun on(k: String, def: Boolean = true) = prefs.getBoolean(k, def)
    private fun num(k: String, def: Int) = prefs.getString(k, null)?.toInt() ?: def
    private val dark get() = prefs.getString("theme", "light") == "dark"
    private val pageColor get() = Color.parseColor(when (prefs.getString("theme", "light")) { "dark" -> "#121416"; "blue" -> "#E8F1FB"; else -> "#FFFFFF" })
    private val barColor get() = if (prefs.getString("theme", "light") == "blue") "#123A66" else "#202326"
    private fun shownNumber(n: String) = if (on("format", false)) android.telephony.PhoneNumberUtils.formatNumber(n, "EG") ?: n else n
    private fun act(a: String, n: String) { when (a) { "call" -> call(n); "sms" -> sms(n); "wa" -> whatsapp(n) } }
    private val prefs by lazy { getSharedPreferences("s", MODE_PRIVATE) }
    private val arabic get() = isArabic(this)
    private fun t(ar: String, en: String) = if (arabic) ar else en
    private var recents = listOf<Item>()
    private var contacts = listOf<Item>()
    private var shown = listOf<Item>()
    private lateinit var input: EditText
    private lateinit var pad: LinearLayout
    private val adapter = Rows()
    private val groups = listOf("بتةث" to "2", "ءاأإآؤئ" to "3", "سشصض" to "4", "دذرز" to "5",
        "جحخ" to "6", "منهويى" to "7", "فقكل" to "8", "طظعغ" to "9",
        "abc" to "2", "def" to "3", "ghi" to "4", "jkl" to "5", "mno" to "6", "pqrs" to "7", "tuv" to "8", "wxyz" to "9")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun bg(c: String) = GradientDrawable().apply { setColor(Color.parseColor(c)); cornerRadius = dp(9).toFloat() }
    private fun key(text: String, color: String = "#ECEEF0", fg: Int = Color.BLACK, click: () -> Unit) =
        Button(this).apply { this.text = text; isAllCaps = false; textSize = 20f; setTextColor(fg); background = bg(color); setOnClickListener { click() } }
    private fun cell(w: Float = 1f, h: Int = 62) = LinearLayout.LayoutParams(0, dp(h), w).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        snapshot = prefs.all.toString()
        if (on("full", false)) window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        requestedOrientation = if (on("rotate", false)) -1 else 1
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(pageColor); layoutDirection = if (arabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR }
        val top = LinearLayout(this).apply { setBackgroundColor(Color.parseColor(barColor)); setPadding(dp(12), dp(4), dp(12), dp(4)) }
        top.addView(TextView(this).apply { text = t("الهاتف", "Phone"); textSize = 20f; setTextColor(Color.WHITE) }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(key("⚙", "#444A50", Color.WHITE) { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }, LinearLayout.LayoutParams(dp(52), dp(44)))
        root.addView(top)
        val list = ListView(this).apply { adapter = this@MainActivity.adapter }
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))

        val bar = LinearLayout(this)
        input = EditText(this).apply {
            hint = t("اكتب اسم أو رقم", "Enter name or number"); inputType = InputType.TYPE_CLASS_TEXT
            showSoftInputOnFocus = false; gravity = Gravity.CENTER
            if (dark) { setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY) }
        }
        bar.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        val del = key("⌫") { val s = input.text; if (s.isNotEmpty()) s.delete(s.length - 1, s.length) }
        del.setOnLongClickListener { input.text.clear(); true }
        bar.addView(del, LinearLayout.LayoutParams(dp(64), dp(48)))
        root.addView(bar)

        pad = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_LTR; setBackgroundColor(Color.parseColor("#70777D")) }
        val labels = listOf("1", "2\nABC بتث", "3\nDEF ا", "4\nGHI سشص", "5\nJKL دذرز", "6\nMNO جحخ",
            "7\nPQRS منهوي", "8\nTUV فقكل", "9\nWXYZ طظعغ", "*", "0 +", "#")
        labels.chunked(3).forEach { r ->
            val row = LinearLayout(this)
            r.forEach { l ->
                val d = l.take(1)
                val k = key(if (on("abc")) l else d) {
                    input.append(d)
                    if (on("tones")) tone.startTone("123456789".indexOf(d).let { if (it >= 0) it + 1 else when (d) { "*" -> 10; "#" -> 11; else -> 0 } }, 120)
                }
                k.isHapticFeedbackEnabled = on("haptic")
                k.setOnTouchListener { v, e -> if (e.action == MotionEvent.ACTION_DOWN && on("haptic")) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); false }
                k.textSize = num("keyText", 16).toFloat()
                k.setOnLongClickListener { if (d == "0") input.append("+") else if (d in "23456789") speed(d); true }
                row.addView(k, cell(h = num("padH", 62)))
            }
            pad.addView(row)
        }
        root.addView(pad)

        val bottom = LinearLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR; setBackgroundColor(Color.parseColor(barColor)) }
        bottom.addView(key("⌨", "#444A50", Color.WHITE) { keyboard() }, cell())
        bottom.addView(key(t("اتصال", "Call"), "#8FCB45") {
            val n = input.text.toString()
            val target = if (n.isNotEmpty() && n.all { it in "0123456789*#+" }) n else shown.firstOrNull()?.number
            if (target != null) call(target)
        }, cell(2.5f))
        bottom.addView(key("▾", "#444A50", Color.WHITE) { pad.visibility = if (pad.visibility == View.VISIBLE) View.GONE else View.VISIBLE }, cell())
        root.addView(bottom)
        setContentView(root)

        input.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = filter()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        intent?.data?.takeIf { it.scheme == "tel" }?.let { input.setText(it.schemeSpecificPart) }
        requestPermissions(arrayOf(READ_CALL_LOG, READ_CONTACTS, CALL_PHONE, READ_PHONE_STATE), 1)
    }

    private fun keyboard() {
        pad.visibility = View.GONE
        input.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, 0)
    }

    override fun onResume() { super.onResume(); if (snapshot != prefs.all.toString()) recreate() else load() }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) = load()
    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun load() = Thread {
        val r = mutableListOf<Item>()
        val c = mutableListOf<Item>()
        if (has(READ_CALL_LOG)) contentResolver.query(CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE),
            null, null, CallLog.Calls.DATE + " DESC")?.use {
            while (it.moveToNext() && r.size < 500) r.add(Item(it.getString(0), it.getString(1) ?: "", it.getInt(2), it.getLong(3)))
        }
        if (has(READ_CONTACTS)) contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            null, null, Phone.DISPLAY_NAME)?.use {
            while (it.moveToNext()) c.add(Item(it.getString(0), it.getString(1) ?: ""))
        }
        runOnUiThread { recents = r.distinctBy { digits(it.number) }; contacts = c.distinctBy { digits(it.number) }; filter() }
    }.start()

    private fun digits(s: String) = s.filter { it.isDigit() }
    private fun t9(name: String) = name.lowercase().map { ch -> groups.firstOrNull { ch in it.first }?.second ?: if (ch == ' ') " " else "" }.joinToString("")

    private fun matches(i: Item, q: String): Boolean {
        if (!q.all { it in "0123456789*#+" }) return i.name?.contains(q, true) == true
        val d = digits(q)
        if (d.isNotEmpty() && digits(i.number).contains(d)) return true
        val words = t9(i.name ?: return false).split(" ")
        return words.indices.any { words.drop(it).joinToString("").startsWith(q) }
    }

    private fun filter() {
        val q = input.text.toString().trim()
        shown = if (q.isEmpty()) recents else {
            val found = recents.filter { matches(it, q) }
            val seen = found.map { digits(it.number) }.toSet()
            val typed = if (q.all { it in "0123456789*#+" }) listOf(Item(t("الرقم المكتوب", "Typed number"), q)) else listOf()
            found + (if (on("useContacts")) contacts.filter { digits(it.number) !in seen && matches(it, q) } else listOf()) + typed
        }
        adapter.notifyDataSetChanged()
    }

    @SuppressLint("MissingPermission")
    private fun call(number: String) {
        if (!has(CALL_PHONE)) { startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))); return }
        val tm = getSystemService(TELECOM_SERVICE) as TelecomManager
        val uri = Uri.fromParts("tel", number, null)
        val sims = if (has(READ_PHONE_STATE)) tm.callCapablePhoneAccounts else emptyList()
        if (sims.size < 2) { tm.placeCall(uri, Bundle()); return }
        val names = sims.mapIndexed { i, h -> tm.getPhoneAccount(h)?.label?.toString() ?: "SIM ${i + 1}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle(t("اختار الشريحة", "Choose SIM")).setItems(names) { _, i ->
            tm.placeCall(uri, Bundle().apply { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, sims[i]) })
        }.show()
    }

    private fun open(uri: String) = try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) }
        catch (e: Exception) { Toast.makeText(this, t("مفيش تطبيق مناسب", "No app found"), Toast.LENGTH_SHORT).show() }
    private fun sms(n: String) = open("sms:" + Uri.encode(n))
    private fun whatsapp(n: String) {
        var d = digits(n)
        d = when { d.startsWith("00") -> d.drop(2); d.startsWith("01") && d.length == 11 -> "2$d"; else -> d }
        open("https://wa.me/$d")
    }

    private fun speed(k: String) {
        val saved = prefs.getString("sp$k", null)
        if (saved != null) { call(saved); return }
        val e = EditText(this).apply { inputType = InputType.TYPE_CLASS_PHONE }
        AlertDialog.Builder(this).setTitle(t("اتصال سريع للزرار $k", "Speed dial $k")).setView(e)
            .setPositiveButton(t("حفظ", "Save")) { _, _ -> if (e.text.isNotBlank()) prefs.edit().putString("sp$k", e.text.toString()).apply() }
            .show()
    }

    inner class Rows : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(p: Int) = shown[p]
        override fun getItemId(p: Int) = p.toLong()

        @SuppressLint("ClickableViewAccessibility")
        override fun getView(p: Int, v: View?, parent: ViewGroup): View {
            val x = shown[p]
            val (label, color) = when (x.type) {
                CallLog.Calls.MISSED_TYPE -> t("فائتة", "Missed") to "#C62828"
                CallLog.Calls.REJECTED_TYPE -> t("مرفوضة", "Rejected") to "#B45309"
                CallLog.Calls.INCOMING_TYPE -> t("واردة", "Incoming") to "#2E7D32"
                CallLog.Calls.OUTGOING_TYPE -> t("صادرة", "Outgoing") to "#1565C0"
                else -> "" to if (dark) "#F4F4F4" else "#16181A"
            }
            val row = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(10)) }
            row.addView(TextView(context()).apply { text = x.name?.takeIf { it.isNotEmpty() } ?: shownNumber(x.number); textSize = num("text", 19).toFloat(); setTextColor(tint(color)) })
            val time = if (x.date > 0) android.text.format.DateUtils.getRelativeTimeSpanString(x.date).toString() else ""
            row.addView(TextView(context()).apply { text = listOf(shownNumber(x.number), label, time).filter { it.isNotEmpty() }.joinToString("  •  "); textSize = 13f; setTextColor(tint(color)) })

            val gestures = GestureDetector(this@MainActivity, object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: MotionEvent): Boolean { call(x.number); return true }
                override fun onLongPress(e: MotionEvent) {
                    AlertDialog.Builder(this@MainActivity).setTitle(x.number)
                        .setItems(arrayOf(t("واتساب", "WhatsApp"), t("رسالة", "SMS"), t("اتصال", "Call"))) { _, i ->
                            when (i) { 0 -> whatsapp(x.number); 1 -> sms(x.number); else -> call(x.number) }
                        }.show()
                }
            })
            var startX = 0f
            var startY = 0f
            row.setOnTouchListener { view, e ->
                gestures.onTouchEvent(e)
                val dx = e.rawX - startX
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { startX = e.rawX; startY = e.rawY }
                    MotionEvent.ACTION_MOVE -> if (on("swipe") && abs(dx) > dp(20) && abs(dx) > abs(e.rawY - startY)) {
                        view.parent.requestDisallowInterceptTouchEvent(true); view.translationX = dx
                    }
                    MotionEvent.ACTION_UP -> { view.translationX = 0f; if (on("swipe")) { if (dx > dp(100)) act(prefs.getString("swipeR", "call")!!, x.number) else if (dx < -dp(100)) act(prefs.getString("swipeL", "sms")!!, x.number) } }
                    MotionEvent.ACTION_CANCEL -> view.translationX = 0f
                }
                true
            }
            return row
        }
        private fun tint(c: String): Int {
            val x = Color.parseColor(c)
            return if (!dark) x else Color.rgb((Color.red(x) + 255) / 2, (Color.green(x) + 255) / 2, (Color.blue(x) + 255) / 2)
        }
        private fun context() = this@MainActivity
    }
}
