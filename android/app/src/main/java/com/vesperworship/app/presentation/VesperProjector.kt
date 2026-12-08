package com.vesperworship.app.presentation

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.vesperworship.app.R

class VesperProjector(context: Context, display: Display) : Presentation(context, display) {
    private lateinit var root: LinearLayout
    private lateinit var logoView: ImageView
    private lateinit var titleView: TextView
    private lateinit var bodyView: TextView
    private lateinit var footerView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B0E11"))
            setPadding(84, 64, 84, 64)
        }
        logoView = ImageView(context).apply {
            setImageResource(R.mipmap.ic_launcher)
            val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 84f, context.resources.displayMetrics).toInt()
            layoutParams = LinearLayout.LayoutParams(px, px).apply { bottomMargin = 24 }
            visibility = View.GONE
        }
        titleView = TextView(context).apply {
            setTextColor(Color.parseColor("#D4A359"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            text = "VESPER"
            setPadding(0, 0, 0, 28)
        }
        bodyView = TextView(context).apply {
            setTextColor(Color.parseColor("#F5F2EB"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 38f)
            typeface = Typeface.SERIF
            gravity = Gravity.CENTER
            text = "Standby — Ready for projection"
        }
        footerView = TextView(context).apply {
            setTextColor(Color.parseColor("#8D99A8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(0, 36, 0, 0)
            text = "STANDBY"
        }
        root.addView(logoView)
        root.addView(titleView)
        root.addView(bodyView)
        root.addView(footerView)
        setContentView(root)
    }

    private fun themeColors(themeId: String): Triple<Int, Int, Int> = when (themeId) {
        "cobalt" -> Triple(Color.parseColor("#0C192C"), Color.parseColor("#F2F6FC"), Color.parseColor("#60A5FA"))
        "amber" -> Triple(Color.parseColor("#1C140B"), Color.parseColor("#FAF3E6"), Color.parseColor("#E0A84B"))
        "forest" -> Triple(Color.parseColor("#0D1F18"), Color.parseColor("#F4F1E8"), Color.parseColor("#C89B3C"))
        "parchment" -> Triple(Color.parseColor("#F6F1E7"), Color.parseColor("#16191D"), Color.parseColor("#9E6F24"))
        else -> Triple(Color.parseColor("#0B0E11"), Color.parseColor("#F5F2EB"), Color.parseColor("#D4A359"))
    }

    fun render(status: String, themeId: String, title: String, subtitle: String, pageText: String, pageInfo: String, scalePercent: Int) {
        if (!::root.isInitialized) return
        val (bg, fg, acc) = themeColors(themeId)
        when (status) {
            "BLACKOUT" -> {
                logoView.visibility = View.GONE
                root.setBackgroundColor(Color.BLACK)
                titleView.text = ""
                bodyView.text = ""
                footerView.text = ""
            }
            "LOGO" -> {
                logoView.visibility = View.VISIBLE
                root.setBackgroundColor(bg)
                titleView.setTextColor(acc)
                bodyView.setTextColor(fg)
                titleView.text = "VESPER"
                bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                bodyView.text = "WORSHIP  •  REHEARSE  •  PRESENT"
                footerView.text = ""
            }
            "LIVE" -> {
                logoView.visibility = View.GONE
                root.setBackgroundColor(bg)
                titleView.setTextColor(acc)
                bodyView.setTextColor(fg)
                titleView.text = if (subtitle.isNotBlank()) "$title  •  $subtitle" else title
                bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 36f * (scalePercent.coerceIn(70, 160) / 100f))
                bodyView.text = pageText
                footerView.text = pageInfo
            }
            else -> {
                logoView.visibility = View.VISIBLE
                root.setBackgroundColor(bg)
                titleView.setTextColor(acc)
                bodyView.setTextColor(fg)
                titleView.text = "VESPER"
                bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                bodyView.text = "Standby — Ready for projection"
                footerView.text = "STANDBY"
            }
        }
    }
}
