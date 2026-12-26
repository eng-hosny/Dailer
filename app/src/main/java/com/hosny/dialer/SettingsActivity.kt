package com.hosny.dialer

import android.os.Bundle
import android.preference.*

@Suppress("DEPRECATION")
class SettingsActivity : PreferenceActivity() {
    private val p by lazy { getSharedPreferences("s", MODE_PRIVATE) }
    private fun t(ar: String, en: String) = if (isArabic(this)) ar else en

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        preferenceManager.sharedPreferencesName = "s"
        val screen = preferenceManager.createPreferenceScreen(this)
        preferenceScreen = screen
        fun group(title: String) = PreferenceCategory(this).also { it.title = title; screen.addPreference(it) }
        fun check(g: PreferenceCategory, k: String, title: String, def: Boolean) =
            g.addPreference(CheckBoxPreference(this).apply { key = k; this.title = title; setDefaultValue(def) })
        fun list(g: PreferenceCategory, k: String, title: String, names: Array<String>, values: Array<String>, def: String) =
            g.addPreference(ListPreference(this).apply {
                key = k; this.title = title; dialogTitle = title; entries = names; entryValues = values; setDefaultValue(def); summary = "%s"
            })
        val sizes = arrayOf(t("صغير", "Small"), t("متوسط", "Medium"), t("كبير", "Large"))
        val actions = arrayOf(t("اتصال", "Call"), t("رسالة", "SMS"), "WhatsApp", t("لا شيء", "None"))
        val codes = arrayOf("call", "sms", "wa", "none")

        var g = group(t("المظهر العام", "Theme and language"))
        val skins = packageManager.queryIntentActivities(android.content.Intent("com.hosny.dialer.THEME"), 0)
        list(g, "theme", t("الثيم", "Theme"),
            (listOf(t("فاتح", "Light"), t("غامق", "Dark"), t("أزرق", "Blue")) + skins.map { it.loadLabel(packageManager).toString() }).toTypedArray(),
            (listOf("light", "dark", "blue") + skins.map { "pkg:" + it.activityInfo.packageName }).toTypedArray(), "light")
        list(g, "lang", t("لغة البرنامج", "App language"), arrayOf("العربية", "English", t("لغة الموبايل", "System")), arrayOf("ar", "en", "sys"), "en")
        g = group(t("الشكل", "Appearance"))
        check(g, "full", t("ملء الشاشة", "Full screen"), false)
        list(g, "text", t("حجم الخط", "Text size"), sizes, arrayOf("16", "19", "23"), "19")
        list(g, "padH", t("ارتفاع لوحة الأرقام", "Dialpad height"), sizes, arrayOf("52", "62", "72"), "62")
        list(g, "keyText", t("خط لوحة الأرقام", "Dialpad text size"), sizes, arrayOf("14", "16", "20"), "16")
        check(g, "abc", t("إظهار الحروف", "Show letters"), true)
        check(g, "format", t("تنسيق رقم التليفون", "Format phone number"), false)
        g = group(t("السلوك", "Behaviour"))
        check(g, "tones", t("صوت الأزرار", "Touch tones"), true)
        check(g, "haptic", t("اهتزاز اللمس", "Haptic feedback"), true)
        check(g, "rotate", t("دوران الشاشة", "Screen rotation"), false)
        check(g, "swipe", t("سحب العناصر", "Swipe items"), true)
        list(g, "swipeR", t("السحب يمين", "Swipe right"), actions, codes, "call")
        list(g, "swipeL", t("السحب شمال", "Swipe left"), actions, codes, "sms")
        g = group(t("البحث وجهات الاتصال", "Search and contacts"))
        check(g, "useContacts", t("البحث في جهات الاتصال كمان", "Search contacts too"), true)
        g.addPreference(Preference(this).apply {
            title = t("مسح الاتصال السريع", "Clear speed dial")
            setOnPreferenceClickListener {
                p.edit().apply { (2..9).forEach { remove("sp$it") } }.apply()
                summary = t("تم المسح", "Cleared"); true
            }
        })
        g = group(t("الاتصال", "Calling"))
        list(g, "sim", t("الشريحة الافتراضية", "Default SIM"), arrayOf(t("اسأل دايمًا", "Ask always"), "SIM 1", "SIM 2"), arrayOf("0", "1", "2"), "0")
        g = group(t("عن البرنامج", "About"))
        g.addPreference(Preference(this).apply { title = t("الإصدار", "Version"); summary = "1.6" })
        g.addPreference(Preference(this).apply { title = t("المطور", "Developer"); summary = "م. محمد حسني سيد\neng_hosnysayed@yahoo.com" })
    }
}
