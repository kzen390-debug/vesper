package com.vesperworship.app.presentation

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

class VesperProjector(context: Context, display: Display) : Presentation(context, display) {
    private lateinit var root: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var bodyView: TextView
    private lateinit var footerView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B1A15"))
            setPadding(84, 64, 84, 64)
        }
        titleView = TextView(context).apply {
            setTextColor(Color.parseColor("#C89B3C"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            text = "VESPER"
            setPadding(0, 0, 0, 28)
        }
        bodyView = TextView(context).apply {
            setTextColor(Color.parseColor("#F6F1E7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 38f)
            typeface = Typeface.SERIF
            gravity = Gravity.CENTER
            text = "Standby — Ready for projection"
        }
        footerView = TextView(context).apply {
            setTextColor(Color.parseColor("#8BA89E"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(0, 36, 0, 0)
            text = "VESPER AUDIENCE DISPLAY"
        }
        root.addView(titleView)
        root.addView(bodyView)
        root.addView(footerView)
        setContentView(root)
    }

    fun render(status: String, title: String, subtitle: String, pageText: String, pageInfo: String, scalePercent: Int) {
        if (!::root.isInitialized) return
        when (status) {
            "BLACKOUT" -> {
                root.setBackgroundColor(Color.BLACK)
                titleView.text = ""
                bodyView.text = ""
                footerView.text = ""
            }
            "LIVE" -> {
                root.setBackgroundColor(Color.parseColor("#0B1A15"))
                titleView.text = if (subtitle.isNotBlank()) "$title  •  $subtitle" else title
                bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 36f * (scalePercent.coerceIn(70, 160) / 100f))
                bodyView.text = pageText
                footerView.text = pageInfo
            }
            else -> {
                root.setBackgroundColor(Color.parseColor("#0B1A15"))
                titleView.text = "VESPER"
                bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
                bodyView.text = "Standby — Ready for projection"
                footerView.text = "STANDBY"
            }
        }
    }
}
