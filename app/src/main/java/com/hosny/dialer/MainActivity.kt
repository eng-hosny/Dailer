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

data class Item(val name: String?, val number: String, val type: Int = 0, val date: Long = 0,
    val dur: Long = 0, val photo: String? = null, val star: Boolean = false, val kind: String = "", val count: Int = 0)

fun isArabic(c: android.content.Context): Boolean {
    val l = c.getSharedPreferences("s", 0).getString("lang", "en")
    return l == "ar" || (l == "sys" && java.util.Locale.getDefault().language == "ar")
}

class MainActivity : Activity() {
    private var snapshot = ""
    private var allCalls = listOf<Item>()
    private var tab = 0
    private val tabs = mutableListOf<TextView>()
    private fun line() = View(this).apply { setBackgroundColor(paint("divider", if (dark) "#3A3F44" else "#D6D6D6")) }
    private val tone by lazy { android.media.ToneGenerator(android.media.AudioManager.STREAM_DTMF, 60) }
    private fun on(k: String, def: Boolean = true) = prefs.getBoolean(k, def)
    private fun num(k: String, def: Int) = prefs.getString(k, null)?.toInt() ?: def
    // Installed theme APK (if selected): only its colors and drawables are read, never code
    private val skinPackage get() = prefs.getString("theme", "light")!!.removePrefix("pkg:")
    private val skin by lazy {
        if (prefs.getString("theme", "light")!!.startsWith("pkg:"))
            try { packageManager.getResourcesForApplication(skinPackage) } catch (e: Exception) { null }
        else null
    }
    private fun hex(name: String, def: String): String {
        val res = skin ?: return def
        val id = res.getIdentifier(name, "color", skinPackage)
        return if (id == 0) def else String.format("#%08X", res.getColor(id, null))
    }
    private fun paint(name: String, def: String) = Color.parseColor(hex(name, def))
    private fun skinDrawable(name: String): android.graphics.drawable.Drawable? {
        val res = skin ?: return null
        val id = res.getIdentifier(name, "drawable", skinPackage)
        return if (id == 0) null else res.getDrawable(id, null)
    }
    private fun skinFlag(name: String): Boolean {
        val res = skin ?: return false
        val id = res.getIdentifier(name, "bool", skinPackage)
        return id != 0 && res.getBoolean(id)
    }
    private fun skinText(name: String): String? {
        val res = skin ?: return null
        val id = res.getIdentifier(name, "string", skinPackage)
        return if (id == 0) null else res.getString(id)
    }
    private val dark get() = prefs.getString("theme", "light") == "dark" || Color.luminance(paint("page", "#FFFFFF")) < 0.4f
    private val pageColor get() = paint("page", when (prefs.getString("theme", "light")) { "dark" -> "#121416"; "blue" -> "#E8F1FB"; else -> "#FFFFFF" })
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
        root.isFocusableInTouchMode = true
        input = EditText(this).apply {
            hint = t("بحث في الأسماء والمكالمات", "Search contacts & call logs"); inputType = InputType.TYPE_CLASS_TEXT
            textSize = 17f; background = bg(if (dark) "#2A2E32" else "#EEF0F2"); setPadding(dp(16), dp(10), dp(16), dp(10))
            if (dark) { setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY) }
            setOnClickListener { pad.visibility = View.GONE }
            setOnFocusChangeListener { _, f -> if (f) pad.visibility = View.GONE }
        }
        val search = LinearLayout(this).apply { setPadding(dp(8), dp(8), dp(8), 0); gravity = Gravity.CENTER_VERTICAL }
        search.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        search.addView(picture(R.drawable.ic_more) { startActivity(Intent(this, SettingsActivity::class.java)) },
            LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(search)
        val strip = LinearLayout(this)
        tabs.clear()
        listOf(Triple(R.drawable.ic_all, t("الكل", "All calls"), hex("outgoing", "#1E9E5A")), Triple(R.drawable.ic_missed, t("فائتة", "Missed"), hex("missed", "#C62828")),
            Triple(R.drawable.ic_in, t("مستلمة", "Received"), hex("incoming", "#0277BD")), Triple(R.drawable.ic_out, t("صادرة", "Outgoing"), hex("outgoing", "#1E9E5A")),
            Triple(R.drawable.ic_star, t("المفضلة", "Favorites"), "#F5A000")).forEachIndexed { i, (ic, name, c) ->
            val v = TextView(this).apply { text = name; textSize = 12f; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(6)); setOnClickListener { select(i) } }
            v.setCompoundDrawables(null, drawable(ic, Color.parseColor(c), 22), null, null)
            tabs.add(v)
            strip.addView(v, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(strip)
        root.addView(line(), -1, dp(1))
        styleTabs()
        val list = ListView(this).apply { adapter = this@MainActivity.adapter }
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))

        list.divider = null
        list.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(v: AbsListView?, state: Int) { if (state == AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) pad.visibility = View.GONE }
            override fun onScroll(v: AbsListView?, a: Int, b: Int, c: Int) {}
        })
        pad = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_LTR; setBackgroundColor(paint("pad", String.format("#%08X", pageColor))) }
        val letters = listOf("", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ", "", "+", "")
        "123456789*0#".map { it.toString() }.chunked(3).forEachIndexed { n, r ->
            val row = LinearLayout(this).apply { isBaselineAligned = false }
            r.forEachIndexed { m, d ->
                val sub = if (on("abc") || d == "0") letters[n * 3 + m] else ""
                val stacked = skinFlag("stacked")
                val label = android.text.SpannableString(if (stacked) "$d\n${sub.ifEmpty { if (d == "1") "∞" else "\u00A0" }}" else "$d $sub")
                label.setSpan(android.text.style.RelativeSizeSpan(0.45f), 1, label.length, 0)
                label.setSpan(android.text.style.ForegroundColorSpan(Color.GRAY), 1, label.length, 0)
                val k = key("", "#00000000", paint("key_text", if (dark) "#FFFFFF" else "#000000")) {
                    input.append(d)
                    if (on("tones")) tone.startTone("123456789".indexOf(d).let { if (it >= 0) it + 1 else when (d) { "*" -> 10; "#" -> 11; else -> 0 } }, 120)
                }
                k.background = GradientDrawable().apply { setColor(paint("key_bg", if (dark) "#2A2E32" else "#FFFFFF")); cornerRadius = dp(40).toFloat(); setStroke(dp(1), paint("key_stroke", "#C4C8CC")) }
                k.text = label; k.textSize = num("keyText", 16) * 2f; k.stateListAnimator = null
                skinDrawable("key")?.let { k.background = it }
                if (stacked) { k.textSize = num("keyText", 16) * 1.7f; k.includeFontPadding = false; k.setPadding(0, 0, 0, 0); k.minHeight = 0; k.minimumHeight = 0 }
                k.setOnTouchListener { v, e -> if (e.action == MotionEvent.ACTION_DOWN && on("haptic")) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); false }
                k.setOnLongClickListener { if (d == "0") input.append("+") else if (d in "23456789") speed(d); true }
                row.addView(k, cell(h = num("padH", 62)))
            }
            pad.addView(row)
        }
        pad.addView(line(), 0, LinearLayout.LayoutParams(-1, dp(1)))
        root.addView(pad)
        root.addView(line(), -1, dp(1))

        val bottom = LinearLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(pageColor) }
        val people = picture(R.drawable.ic_person) { open("content://contacts/people/") }
        people.setOnLongClickListener { keyboard(); true }
        bottom.addView(people, cell())
        val callText = skinText("call_text")
        val green: View = if (callText != null) Button(this).apply {
            text = callText; isAllCaps = false; textSize = 22f; setTextColor(Color.WHITE); stateListAnimator = null
            background = skinDrawable("call_button")
        } else ImageButton(this).apply {
            val custom = skinDrawable("call_button")
            if (custom != null) setImageDrawable(custom) else setImageResource(R.drawable.call_pill)
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = null; setPadding(0, 0, 0, 0)
        }
        green.contentDescription = t("اتصال", "Call")
        green.setOnClickListener {
            if (pad.visibility != View.VISIBLE) pad.visibility = View.VISIBLE
            else {
                val n = input.text.toString()
                val target = if (n.isNotEmpty() && n.all { it in "0123456789*#+" }) n else shown.firstOrNull()?.number
                if (target != null) call(target)
            }
        }
        bottom.addView(green, if (callText != null) cell(2.8f, 58)
            else LinearLayout.LayoutParams(dp(134), dp(60)).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) })
        val del = picture(R.drawable.ic_del) { val x = input.text; if (x.isNotEmpty()) x.delete(x.length - 1, x.length) }
        del.setOnLongClickListener { if (input.text.isEmpty()) select(1) else input.text.clear(); true }
        bottom.addView(del, cell())
        root.addView(bottom)
        for ((button, icon) in listOf(people to "ic_contacts", del to "ic_delete")) {
            val back = skinDrawable("side_button") ?: continue
            button.background = back
            skinDrawable(icon)?.let { button.clearColorFilter(); button.setImageDrawable(it) }
            button.layoutParams = cell(1f, 58)
        }
        if (skinFlag("floating")) {
            // Keypad sits over the call list so the list shows through its translucent background
            val at = root.indexOfChild(list)
            root.removeView(list); root.removeView(pad); root.removeView(bottom)
            root.removeViewAt(at)
            pad.setBackgroundColor(Color.TRANSPARENT); bottom.setBackgroundColor(Color.TRANSPARENT)
            val overlay = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; isClickable = true
                setBackgroundColor(paint("pad", "#CC000000")); addView(pad); addView(bottom)
            }
            val frame = FrameLayout(this)
            frame.addView(list, -1, -1)
            frame.addView(overlay, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            root.addView(frame, at, LinearLayout.LayoutParams(-1, 0, 1f))
            overlay.background = GradientDrawable().apply {
                setColor(paint("pad", "#B3FFFFFF"))
                val r = dp(24).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            overlay.setPadding(dp(10), dp(8), dp(10), dp(10))
            if (skinFlag("round_sides")) {
                for (button in listOf(people, del)) {
                    button.layoutParams = LinearLayout.LayoutParams(dp(58), dp(58)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
                    button.setPadding(dp(15), dp(15), dp(15), dp(15))
                    button.scaleType = ImageView.ScaleType.FIT_CENTER
                }
                green.layoutParams = LinearLayout.LayoutParams(0, dp(58), 1f).apply { setMargins(dp(14), dp(4), dp(14), dp(4)) }
            }
            list.clipToPadding = false
            overlay.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (list.paddingBottom != v.height) list.post { list.setPadding(0, 0, 0, v.height) }
            }
        }
        setContentView(root)

        input.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = filter()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        intent?.data?.takeIf { it.scheme == "tel" }?.let { input.setText(it.schemeSpecificPart) }
        requestPermissions(arrayOf(READ_CALL_LOG, READ_CONTACTS, CALL_PHONE, READ_PHONE_STATE, "android.permission.READ_PHONE_NUMBERS"), 1)
    }

    private fun styleTabs() = tabs.forEachIndexed { i, v ->
        v.setTextColor(if (dark) Color.WHITE else Color.DKGRAY)
        v.setTypeface(null, if (i == tab) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        v.background = if (i == tab) bg(if (dark) "#33383D" else "#E3F3E9") else null
    }

    private fun select(i: Int) { tab = i; styleTabs(); filter() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (tab != 0) select(0) else super.onBackPressed() }

    private fun keyboard() {
        pad.visibility = View.GONE
        input.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, 0)
    }

    override fun onResume() { super.onResume(); if (snapshot != prefs.all.toString()) recreate() else { watch(); load() } }
    // Leaving the app (another app, home, screen off) clears what was typed
    override fun onStop() { super.onStop(); input.text.clear() }
    override fun onPause() { super.onPause(); contentResolver.unregisterContentObserver(observer); handler.removeCallbacks(reload) }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val reload = Runnable { load() }
    private val observer = object : android.database.ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) { handler.removeCallbacks(reload); handler.postDelayed(reload, 500) }
    }
    private fun watch() {
        contentResolver.unregisterContentObserver(observer)
        if (has(READ_CALL_LOG)) contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
        if (has(READ_CONTACTS)) contentResolver.registerContentObserver(android.provider.ContactsContract.AUTHORITY_URI, true, observer)
    }

    private fun drawable(id: Int, color: Int, size: Int) = getDrawable(id)!!.mutate().apply { setTint(color); setBounds(0, 0, dp(size), dp(size)) }
    private fun picture(id: Int, click: () -> Unit) = ImageButton(this).apply {
        setImageResource(id); setColorFilter(Color.GRAY); background = null; setOnClickListener { click() }
    }
    private val photos = android.util.LruCache<String, android.graphics.Bitmap>(200)
    private fun photo(uri: String) = photos.get(uri) ?: try {
        contentResolver.openInputStream(Uri.parse(uri))?.use { android.graphics.BitmapFactory.decodeStream(it) }?.also { photos.put(uri, it) }
    } catch (e: Exception) { null }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) { watch(); load() }
    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun load() = Thread {
        val r = mutableListOf<Item>()
        val c = mutableListOf<Item>()
        if (has(READ_CONTACTS)) contentResolver.query(Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.PHOTO_THUMBNAIL_URI, Phone.STARRED, Phone.TYPE, Phone.LABEL),
            null, null, Phone.DISPLAY_NAME)?.use {
            while (it.moveToNext()) c.add(Item(it.getString(0), it.getString(1) ?: "", photo = it.getString(2), star = it.getInt(3) == 1,
                kind = Phone.getTypeLabel(resources, it.getInt(4), it.getString(5)).toString()))
        }
        if (has(READ_CALL_LOG)) contentResolver.query(CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION),
            null, null, CallLog.Calls.DATE + " DESC")?.use {
            while (it.moveToNext()) r.add(Item(it.getString(0), it.getString(1) ?: "", it.getInt(2), it.getLong(3), it.getLong(4)))
        }
        val byNumber = c.associateBy { same(it.number) }
        val merged = r.groupBy { same(it.number) }.map { (k, calls) ->
            val x = calls.first()
            val p = byNumber[k]
            x.copy(name = p?.name ?: x.name, photo = p?.photo, star = p?.star == true, kind = p?.kind ?: "", count = calls.size)
        }
        val every = r.map { x -> val p = byNumber[same(x.number)]; x.copy(name = p?.name ?: x.name, photo = p?.photo, star = p?.star == true, kind = p?.kind ?: "") }
        runOnUiThread { allCalls = every; recents = merged; contacts = c.distinctBy { same(it.number) }; filter() }
    }.start()

    private fun same(n: String) = digits(n).takeLast(10).ifEmpty { n }
    private fun digits(s: String) = s.filter { it.isDigit() }
    private fun dialable(q: String) = q.all { it in "0123456789*#+" }

    // T9 match ignoring spaces; a leading "0" typed as a name (0 Hosny) also counts as the letter O
    private fun hit(name: String, q: String): IntRange? {
        if (!dialable(q)) { val i = name.indexOf(q, ignoreCase = true); return if (i < 0) null else i until i + q.length }
        for (zeroIsO in listOf(false, true)) {
            val code = StringBuilder()
            val at = mutableListOf<Int>()
            name.lowercase().forEachIndexed { i, ch ->
                val d = if (ch.isDigit()) (if (ch == '0' && zeroIsO) "6" else ch.toString()) else groups.firstOrNull { ch in it.first }?.second
                if (d != null) { code.append(d); at.add(i) }
            }
            for (k in at.indices) if ((at[k] == 0 || name.getOrNull(at[k] - 1) == ' ') && code.startsWith(q, k)) return at[k]..at[k + q.length - 1]
        }
        return null
    }

    private fun numberHit(number: String, q: String): IntRange? {
        val d = digits(q)
        if (d.isEmpty() || !dialable(q)) return null
        val at = number.indices.filter { number[it].isDigit() }
        val i = at.map { number[it] }.joinToString("").indexOf(d)
        return if (i < 0) null else at[i]..at[i + d.length - 1]
    }

    private fun mark(text: String, range: IntRange?): CharSequence = android.text.SpannableString(text).apply {
        if (range != null && range.last < length) {
            setSpan(android.text.style.ForegroundColorSpan(Color.parseColor("#FF6D00")), range.first, range.last + 1, 0)
            setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), range.first, range.last + 1, 0)
        }
    }

    private fun matches(i: Item, q: String) = numberHit(i.number, q) != null || i.name?.let { hit(it, q) } != null

    private fun byType(type: Int) = allCalls.filter { it.type == type }.groupBy { same(it.number) }.map { (_, c) -> c.first().copy(count = c.size) }

    private fun filter() {
        val q = input.text.toString().trim()
        val base = when (tab) {
            1 -> byType(CallLog.Calls.MISSED_TYPE)
            2 -> byType(CallLog.Calls.INCOMING_TYPE)
            3 -> byType(CallLog.Calls.OUTGOING_TYPE)
            4 -> contacts.filter { it.star }
            else -> recents
        }
        shown = if (q.isEmpty()) base else {
            val found = base.filter { matches(it, q) }
            val seen = found.map { same(it.number) }.toSet()
            val more = if (tab == 0 && on("useContacts")) contacts.filter { same(it.number) !in seen && matches(it, q) } else listOf()
            val typed = if (tab == 0 && dialable(q)) listOf(Item(t("الرقم المكتوب", "Typed number"), q)) else listOf()
            found + more + typed
        }
        adapter.notifyDataSetChanged()
    }

    @SuppressLint("MissingPermission")
    private fun call(number: String) {
        if (!has(CALL_PHONE)) { startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))); return }
        val tm = getSystemService(TELECOM_SERVICE) as TelecomManager
        val uri = Uri.fromParts("tel", number, null)
        try {
            val sims = if (has(READ_PHONE_STATE)) tm.callCapablePhoneAccounts else emptyList()
            if (sims.size < 2) { tm.placeCall(uri, Bundle()); return }
            val fixed = sims.getOrNull((prefs.getString("sim", "0") ?: "0").toInt() - 1)
            if (fixed != null) { tm.placeCall(uri, Bundle().apply { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, fixed) }); return }
            val names = sims.mapIndexed { i, h ->
                val label = try { tm.getPhoneAccount(h)?.label?.toString() } catch (e: SecurityException) { null }
                label ?: "SIM ${i + 1}"
            }.toTypedArray()
            AlertDialog.Builder(this).setTitle(t("اختار الشريحة", "Choose SIM")).setItems(names) { _, i ->
                try { tm.placeCall(uri, Bundle().apply { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, sims[i]) }) }
                catch (e: Exception) { dial(uri) }
            }.show()
        } catch (e: Exception) { dial(uri) }
    }

    private fun dial(uri: Uri) = try { startActivity(Intent(Intent.ACTION_DIAL, uri)) }
        catch (e: Exception) { Toast.makeText(this, t("تعذر الاتصال", "Call failed"), Toast.LENGTH_SHORT).show() }

    private fun open(uri: String) = try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) }
        catch (e: Exception) { Toast.makeText(this, t("مفيش تطبيق مناسب", "No app found"), Toast.LENGTH_SHORT).show() }
    private fun sms(n: String) = open("sms:" + Uri.encode(n))
    private fun whatsapp(n: String) {
        var d = digits(n)
        d = when { d.startsWith("00") -> d.drop(2); d.startsWith("01") && d.length == 11 -> "2$d"; else -> d }
        open("https://wa.me/$d")
    }

    private fun card(color: String, radius: Int = 16) = GradientDrawable().apply { setColor(Color.parseColor(color)); cornerRadius = dp(radius).toFloat() }
    private fun circle(color: String) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor(color)) }

    // Full-screen history page: header, round action buttons, then calls grouped by day
    private fun details(x: Item) {
        val dialog = android.app.Dialog(this, if (dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        val ink = if (dark) Color.WHITE else Color.parseColor("#16181A")
        val surface = if (dark) "#22262A" else "#FFFFFF"
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(24))
            layoutDirection = if (arabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        fun label(v: String, size: Float, c: Int = ink, bold: Boolean = false) = TextView(this).apply {
            text = v; textSize = size; setTextColor(c); if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val face = ImageView(this).apply {
            val bitmap = x.photo?.let { photo(it) }
            if (bitmap != null) { setImageBitmap(bitmap); scaleType = ImageView.ScaleType.CENTER_CROP }
            else { setImageResource(R.drawable.ic_person); setColorFilter(Color.WHITE); setPadding(dp(22), dp(22), dp(22), dp(22)) }
            background = circle("#9AA5AD"); clipToOutline = true
        }
        page.addView(face, LinearLayout.LayoutParams(dp(104), dp(104)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        page.addView(label(x.name?.takeIf { it.isNotEmpty() } ?: shownNumber(x.number), 24f, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) })
        page.addView(label("${x.kind} ${shownNumber(x.number)}".trim(), 15f, Color.GRAY).apply { gravity = Gravity.CENTER })

        val actions = LinearLayout(this).apply { setPadding(0, dp(18), 0, dp(10)) }
        fun action(icon: Int, name: String, color: String, run: () -> Unit) {
            val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setOnClickListener { run() } }
            val round = ImageView(this).apply { setImageResource(icon); setColorFilter(Color.WHITE); background = circle(color); setPadding(dp(15), dp(15), dp(15), dp(15)) }
            column.addView(round, dp(54), dp(54))
            column.addView(label(name, 12f).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) })
            actions.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
        }
        action(R.drawable.ic_all, t("اتصال", "Call"), hex("outgoing", "#1E9E5A")) { call(x.number) }
        action(R.drawable.ic_chat, t("رسالة", "SMS"), hex("incoming", "#0277BD")) { sms(x.number) }
        action(R.drawable.ic_chat, "WhatsApp", "#25D366") { whatsapp(x.number) }
        action(R.drawable.ic_person, t("جهة الاتصال", "Contact"), "#7E57C2") { openWith(x.number) }
        page.addView(actions)

        var day = ""
        val calls = allCalls.filter { same(it.number) == same(x.number) }.take(50)
        if (calls.isEmpty()) page.addView(label(t("مفيش مكالمات", "No calls yet"), 15f, Color.GRAY).apply { gravity = Gravity.CENTER })
        calls.forEach { c ->
            val d = when {
                android.text.format.DateUtils.isToday(c.date) -> t("النهارده", "Today")
                android.text.format.DateUtils.isToday(c.date + 86_400_000L) -> t("امبارح", "Yesterday")
                else -> android.text.format.DateFormat.getMediumDateFormat(this).format(java.util.Date(c.date))
            }
            if (d != day) { day = d; page.addView(label(d, 13f, Color.GRAY, true).apply { setPadding(dp(4), dp(14), dp(4), dp(2)) }) }
            val (name, color, icon) = when (c.type) {
                CallLog.Calls.MISSED_TYPE -> Triple(t("فائتة", "Missed"), hex("missed", "#C62828"), R.drawable.ic_missed)
                CallLog.Calls.REJECTED_TYPE -> Triple(t("مرفوضة", "Rejected"), "#B45309", R.drawable.ic_missed)
                CallLog.Calls.OUTGOING_TYPE -> Triple(t("صادرة", "Outgoing"), hex("outgoing", "#1E9E5A"), R.drawable.ic_out)
                else -> Triple(t("مستلمة", "Received"), hex("incoming", "#0277BD"), R.drawable.ic_in)
            }
            val item = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; background = card(surface); setPadding(dp(14), dp(12), dp(14), dp(12)) }
            item.addView(ImageView(this).apply { setImageResource(icon); setColorFilter(Color.parseColor(color)) }, dp(24), dp(24))
            val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(14), 0) }
            text.addView(label(name, 16f, bold = true))
            text.addView(label(android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(c.date)), 13f, Color.GRAY))
            item.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            item.addView(label(android.text.format.DateUtils.formatElapsedTime(c.dur), 14f, Color.GRAY))
            page.addView(item, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        dialog.setContentView(ScrollView(this).apply { setBackgroundColor(Color.parseColor(if (dark) "#121416" else "#F2F4F6")); addView(page) })
        dialog.show()
    }

    // Opens the contact's page in whichever contacts app the phone uses; unsaved numbers open "new contact"
    private fun openWith(n: String) {
        var page: Uri? = null
        if (has(READ_CONTACTS)) contentResolver.query(
            Uri.withAppendedPath(android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n)),
            arrayOf("_id", "lookup"), null, null, null)?.use {
            if (it.moveToFirst()) page = android.provider.ContactsContract.Contacts.getLookupUri(it.getLong(0), it.getString(1))
        }
        val intent = page?.let { Intent(Intent.ACTION_VIEW).setDataAndType(it, android.provider.ContactsContract.Contacts.CONTENT_ITEM_TYPE) }
            ?: Intent(Intent.ACTION_INSERT, android.provider.ContactsContract.Contacts.CONTENT_URI).putExtra("phone", n)
        try { startActivity(intent) } catch (e: Exception) { Toast.makeText(this, t("مفيش تطبيق مناسب", "No app found"), Toast.LENGTH_SHORT).show() }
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

        override fun getView(p: Int, v: View?, parent: ViewGroup): View {
            val h = v?.tag as? Holder ?: Holder()
            h.bind(shown[p])
            return h.frame
        }

        private fun text(size: Float, end: Boolean = false) = TextView(context()).apply {
            textSize = size; maxLines = 1; if (end) gravity = Gravity.END
        }

        // One set of views per visible row, reused while scrolling
        @SuppressLint("ClickableViewAccessibility")
        inner class Holder {
            lateinit var item: Item
            val row = LinearLayout(context()).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(4), dp(4), dp(4)) }
            val frame = FrameLayout(context())
            private val hint = TextView(context()).apply { textSize = 17f; setTextColor(Color.WHITE); setPadding(dp(24), 0, dp(24), 0) }

            // Green behind a swipe to the right, blue behind a swipe to the left
            private fun reveal(dx: Float) {
                val right = dx > 0
                frame.setBackgroundColor(Color.parseColor(if (right) "#1E9E5A" else "#1976D2"))
                val action = prefs.getString(if (right) "swipeR" else "swipeL", if (right) "call" else "sms")
                hint.text = when (action) { "call" -> "✆  " + t("اتصال", "Call"); "sms" -> "✉  " + t("رسالة", "SMS"); "wa" -> "WhatsApp"; else -> "" }
                hint.textDirection = View.TEXT_DIRECTION_LOCALE
                hint.gravity = if (right) Gravity.LEFT else Gravity.RIGHT
                hint.alpha = (abs(dx) / dp(100)).coerceAtMost(1f)
            }

            private fun settle() {
                row.animate().translationX(0f).setDuration(220)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .withEndAction { frame.setBackgroundColor(Color.TRANSPARENT); hint.text = "" }.start()
            }
            private val round = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setOval(0, 0, v.width, v.height)
            }
            private val initial = text(24f).apply { setTextColor(Color.WHITE); gravity = Gravity.CENTER; background = bg("#9AA5AD"); outlineProvider = round; clipToOutline = true }
            private val image = ImageView(context()).apply { scaleType = ImageView.ScaleType.CENTER_CROP; outlineProvider = round; clipToOutline = true }
            private val star = text(18f).apply { text = "★"; setTextColor(Color.parseColor("#FFC107")) }
            private val name = text(num("text", 19).toFloat())
            private val phone = text(13f).apply { setTextColor(Color.GRAY) }
            private val time = text(12f)
            private val count = text(16f, true)
            private val length = text(12f, true).apply { setTextColor(Color.GRAY) }

            init {
                frame.tag = this
                row.setBackgroundColor(pageColor)
                frame.addView(hint, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
                frame.addView(row, -1, -2)
                val face = FrameLayout(context())
                face.addView(initial, -1, -1); face.addView(image, -1, -1); face.addView(star)
                row.addView(face, LinearLayout.LayoutParams(dp(54), dp(54)))
                val mid = LinearLayout(context()).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(6), 0) }
                mid.addView(name); mid.addView(phone); mid.addView(time)
                row.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
                val side = LinearLayout(context()).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
                count.compoundDrawablePadding = dp(4)
                side.addView(count, -2, -2); side.addView(length, -2, -2)
                row.addView(side, LinearLayout.LayoutParams(-2, -2))
                val gestures = GestureDetector(this@MainActivity, object : GestureDetector.SimpleOnGestureListener() {
                    override fun onSingleTapUp(e: MotionEvent): Boolean {
                        if (item.count > 0 && e.x >= side.left && e.x <= side.right) details(item) else openWith(item.number)
                        return true
                    }
                    override fun onLongPress(e: MotionEvent) {
                        AlertDialog.Builder(this@MainActivity).setTitle(item.number)
                            .setItems(arrayOf(t("واتساب", "WhatsApp"), t("رسالة", "SMS"), t("اتصال", "Call"), t("سجل الرقم", "Number history"))) { _, i ->
                                when (i) { 0 -> whatsapp(item.number); 1 -> sms(item.number); 2 -> call(item.number); else -> details(item) }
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
                            view.parent.requestDisallowInterceptTouchEvent(true); reveal(dx); view.translationX = dx
                        }
                        MotionEvent.ACTION_UP -> { settle(); if (on("swipe")) { if (dx > dp(100)) act(prefs.getString("swipeR", "call")!!, item.number) else if (dx < -dp(100)) act(prefs.getString("swipeL", "sms")!!, item.number) } }
                        MotionEvent.ACTION_CANCEL -> settle()
                    }
                    true
                }
            }

            fun bind(x: Item) {
                item = x
                row.animate().cancel(); row.translationX = 0f
                frame.setBackgroundColor(Color.TRANSPARENT); hint.text = ""
                val (label, color) = when (x.type) {
                    CallLog.Calls.MISSED_TYPE -> t("فائتة", "Missed") to hex("missed", "#C62828")
                    CallLog.Calls.REJECTED_TYPE -> t("مرفوضة", "Rejected") to "#B45309"
                    CallLog.Calls.INCOMING_TYPE -> t("واردة", "Incoming") to hex("incoming", "#0277BD")
                    CallLog.Calls.OUTGOING_TYPE -> t("صادرة", "Outgoing") to hex("outgoing", "#1E9E5A")
                    else -> "" to "#808080"
                }
                val main = if (x.type == CallLog.Calls.MISSED_TYPE) tint(color) else paint("text", if (dark) "#FFFFFF" else "#16181A")
                val q = input.text.toString().trim()
                val named = x.name?.takeIf { it.isNotEmpty() }
                val number = shownNumber(x.number)
                initial.text = named?.take(1) ?: "#"
                image.setImageBitmap(x.photo?.let { photo(it) })
                star.visibility = if (x.star) View.VISIBLE else View.GONE
                name.text = if (named != null) mark(named, if (q.isEmpty()) null else hit(named, q)) else mark(number, numberHit(number, q))
                name.setTextColor(main)
                val prefix = if (x.kind.isEmpty()) "" else "${x.kind} "
                phone.text = mark(prefix + number, numberHit(number, q)?.let { it.first + prefix.length..it.last + prefix.length })
                time.text = if (x.date > 0) android.text.format.DateUtils.getRelativeTimeSpanString(x.date) else ""
                time.setTextColor(tint(color))
                val shownCount = if (x.count > 0) View.VISIBLE else View.GONE
                count.visibility = shownCount; length.visibility = shownCount
                count.text = "(${x.count})"; count.setTextColor(main)
                val icon = when (x.type) { CallLog.Calls.OUTGOING_TYPE -> R.drawable.ic_out; CallLog.Calls.MISSED_TYPE -> R.drawable.ic_missed; else -> R.drawable.ic_in }
                count.setCompoundDrawablesRelative(drawable(icon, tint(color), 20), null, null, null)
                length.text = "$label " + android.text.format.DateUtils.formatElapsedTime(x.dur)
            }
        }

        private fun tint(c: String): Int {
            val x = Color.parseColor(c)
            return if (!dark) x else Color.rgb((Color.red(x) + 255) / 2, (Color.green(x) + 255) / 2, (Color.blue(x) + 255) / 2)
        }
        private fun context() = this@MainActivity
    }
}
