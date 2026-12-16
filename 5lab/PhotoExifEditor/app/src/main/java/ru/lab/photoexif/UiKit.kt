package ru.lab.photoexif

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*

/** Общие элементы интерфейса и блокировка повторных нажатий. Не работает с файлами. */
class UiKit(val activity: Activity, private val canAct: () -> Boolean) {
    lateinit var status: TextView
        private set
    // Общая палитра и порядок полей совпадают с моделью ExifDraft.
    val ink = Color.rgb(25, 39, 61)
    val muted = Color.rgb(82, 98, 120)
    val blue = Color.rgb(36, 89, 166)
    val background = Color.rgb(243, 246, 251)
    val labels = listOf("Дата создания", "Широта", "Долгота", "Производитель устройства", "Модель устройства")

    // Переводим dp в пиксели с учётом плотности экрана.
    fun dp(value: Int) = (value * activity.resources.displayMetrics.density + 0.5f).toInt()
    // Создаём фон со скруглениями без отдельных XML-файлов.
    fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    // Общий шаблон экранов: заголовок, описание и строка состояния.
    fun page(title: String, subtitle: String, scroll: Boolean = true): LinearLayout {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(16), dp(20), dp(20)); setBackgroundColor(this@UiKit.background)
            isFocusableInTouchMode = true
        }
        if (scroll) activity.setContentView(ScrollView(activity).apply { isFillViewport = true; addView(root) }) else activity.setContentView(root)
        text(root, title, 30, ink, true)
        text(root, subtitle, 15, muted)
        status = text(root, "", 14, blue)
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        root.requestFocus()
        return root
    }

    // Контейнер для фотографии, тегов или полей формы.
    fun card(parent: LinearLayout) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL; background = rounded(Color.WHITE, 18)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(4) })
    }
    // Добавляем текст с едиными отступами и стилем.
    fun text(parent: LinearLayout, value: String, size: Int, color: Int, bold: Boolean = false) = TextView(activity).apply {
        text = value; textSize = size.toFloat(); setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3); bottomMargin = dp(5) })
    }
    // Все кнопки блокируют повторные действия во время фоновой операции или системного диалога.
    fun button(parent: LinearLayout, title: String, primary: Boolean, action: () -> Unit) {
        val button = Button(activity).apply {
            text = title; isAllCaps = false; textSize = 16f; gravity = Gravity.CENTER
            setTextColor(if (primary) Color.WHITE else blue)
            background = rounded(if (primary) blue else Color.rgb(226, 234, 247), 12)
            minHeight = dp(48); setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { if (canAct()) action() }
        }
        parent.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2).apply { topMargin = dp(8) })
    }

}
