package com.navhud.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*

/** Tiny programmatic-UI helpers (keeps the project free of layout XML). */
fun Context.dp(v: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

fun Context.bigButton(text: String, color: Int, onClick: () -> Unit): Button = Button(this).apply {
    this.text = text
    textSize = 26f
    setTextColor(Color.BLACK)
    typeface = android.graphics.Typeface.DEFAULT_BOLD
    background = GradientDrawable().apply { setColor(color); cornerRadius = dp(18).toFloat() }
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { setMargins(dp(24), dp(12), dp(24), dp(12)) }
    setOnClickListener { onClick() }
}

fun Context.header(text: String) = TextView(this).apply {
    this.text = text; textSize = 14f; setTextColor(0xFF39FF14.toInt()); typeface = android.graphics.Typeface.DEFAULT_BOLD
    setPadding(0, dp(20), 0, dp(6))
}

fun Context.label(text: String, size: Float = 16f, color: Int = Color.WHITE) = TextView(this).apply {
    this.text = text; textSize = size; setTextColor(color)
}

fun Context.swatch(color: Int, selected: Boolean, onClick: () -> Unit) = View(this).apply {
    background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL; setColor(color)
        setStroke(if (selected) dp(4) else dp(1), if (selected) Color.WHITE else 0xFF555555.toInt())
    }
    layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { setMargins(dp(5), dp(4), dp(5), dp(4)) }
    setOnClickListener { onClick() }
}

fun Context.spinner(items: List<String>, selected: Int, onPick: (Int) -> Unit) = Spinner(this).apply {
    adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, items)
    setSelection(selected)
    var first = true
    onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { if (first) { first = false; return }; onPick(pos) }
        override fun onNothingSelected(p: AdapterView<*>?) {}
    }
}

fun gravityCenter() = Gravity.CENTER
