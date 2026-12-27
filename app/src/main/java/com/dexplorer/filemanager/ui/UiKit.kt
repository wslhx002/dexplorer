package com.dexplorer.filemanager.ui

import android.graphics.Typeface
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.dexplorer.filemanager.R
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton

abstract class ToolActivity : AppCompatActivity() {
    protected fun setToolContent(title: String, content: View, subtitle: String? = null) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.paper))
            fitsSystemWindows = true
        }
        val toolbar = MaterialToolbar(this).apply {
            this.title = title
            this.subtitle = subtitle
            setTitleTextColor(getColor(R.color.ink))
            setSubtitleTextColor(getColor(R.color.accent))
            setBackgroundColor(getColor(R.color.paper))
            navigationIcon = getDrawable(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            setNavigationOnClickListener { finish() }
        }
        root.addView(toolbar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(false)
    }
}

fun AppCompatActivity.label(text: String, size: Float = 14f, bold: Boolean = false): TextView = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(getColor(R.color.ink))
    if (bold) setTypeface(typeface, Typeface.BOLD)
    setLineSpacing(0f, 1.15f)
}

fun AppCompatActivity.actionButton(text: String, onClick: () -> Unit): MaterialButton = MaterialButton(this).apply {
    this.text = text
    setOnClickListener { onClick() }
}

fun AppCompatActivity.verticalPage(padding: Int = 48): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(padding, padding / 2, padding, padding)
}
