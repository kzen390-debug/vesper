package com.vesperworship.app.presentation

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import java.io.File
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
    private var cachedBgPath: String = ""
    private var cachedBgDrawable: LayerDrawable? = null

    private fun applyBackground(bgColor: Int, customBgPath: String, blackout: Boolean) {
        if (blackout) {
            root.setBackgroundColor(Color.BLACK)
            return
        }
        if (customBgPath.isNotBlank()) {
            if (customBgPath != cachedBgPath || cachedBgDrawable == null) {
                cachedBgPath = customBgPath
                cachedBgDrawable = runCatching {
                    val f = File(customBgPath)
                    if (!f.exists()) null else {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(f.absolutePath, bounds)
                        var sample = 1
                        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
                        while (maxDim / sample > 1920) sample *= 2
                        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                        val bmp = BitmapFactory.decodeFile(f.absolutePath, opts)
                        if (bmp != null) {
                            LayerDrawable(arrayOf(BitmapDrawable(context.resources, bmp), ColorDrawable(Color.parseColor("#8806090E"))))
                        } else null
                    }
                }.getOrNull()
            }
            val d = cachedBgDrawable
            if (d != null) {
                root.background = d
                return
            }
        } else if (cachedBgPath.isNotEmpty() || cachedBgDrawable != null) {
            cachedBgPath = ""
            cachedBgDrawable = null
        }
        root.setBackgroundColor(bgColor)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B0E11"))
            setPadding(84, 56, 84, 56)
        }
        val emblemBmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#131C2B") }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 6f
                color = Color.parseColor("#D4A359")
            }
            val rect = RectF(8f, 8f, 248f, 248f)
            c.drawRoundRect(rect, 56f, 56f, bgPaint)
            c.drawRoundRect(rect, 56f, 56f, borderPaint)
            val vPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 20f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = Color.parseColor("#F5F2EB")
            }
            val vPath = Path().apply {
                moveTo(68f, 74f)
                lineTo(128f, 188f)
                lineTo(188f, 74f)
            }
            c.drawPath(vPath, vPaint)
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D4A359") }
            c.drawCircle(128f, 78f, 11f, dotPaint)
        }
        logoView = ImageView(context).apply {
            setImageBitmap(emblemBmp)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 116f, context.resources.displayMetrics).toInt()
            layoutParams = LinearLayout.LayoutParams(px, px).apply { bottomMargin = 24 }
            visibility = View.GONE
        }
        titleView = TextView(context).apply {
            setTextColor(Color.parseColor("#D4A359"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            text = "VESPER"
            setPadding(0, 0, 0, 22)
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(0, 28, 0, 0)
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

    private fun resolveTypeface(fontFamily: String, fontWeight: String): Typeface {
        val base = when (fontFamily.lowercase()) {
            "sans" -> Typeface.SANS_SERIF
            "mono" -> Typeface.MONOSPACE
            else -> Typeface.SERIF
        }
        val style = if (fontWeight.equals("bold", ignoreCase = true) || fontWeight.equals("medium", ignoreCase = true)) {
            Typeface.BOLD
        } else {
            Typeface.NORMAL
        }
        return Typeface.create(base, style)
    }

    private fun resolveGravity(textAlign: String): Int = when (textAlign.lowercase()) {
        "left" -> Gravity.START or Gravity.CENTER_VERTICAL
        "right" -> Gravity.END or Gravity.CENTER_VERTICAL
        else -> Gravity.CENTER
    }

    private fun computeAutoFitSp(text: String, baseSp: Float): Float {
        val len = text.length
        val lines = text.count { it == '\n' } + 1
        val factor = when {
            len > 360 || lines >= 8 -> 0.64f
            len > 260 || lines >= 6 -> 0.76f
            len > 170 || lines >= 5 -> 0.86f
            else -> 1.0f
        }
        return (baseSp * factor).coerceIn(18f, 68f)
    }

    fun render(
        status: String,
        themeId: String,
        title: String,
        subtitle: String,
        pageText: String,
        pageInfo: String,
        scalePercent: Int,
        sourceKind: String = "SCRIPTURE",
        currentPage: Int = 0,
        fontFamily: String = "serif",
        fontWeight: String = "normal",
        textAlign: String = "center",
        lineSpacingPct: Int = 135,
        customBgPath: String = ""
    ) {
        if (!::root.isInitialized) return
        val (bg, fg, acc) = themeColors(themeId)
        val scale = scalePercent.coerceIn(70, 160) / 100f
        val lineMult = lineSpacingPct.coerceIn(105, 190) / 100f

        when (status) {
            "BLACKOUT" -> {
                logoView.visibility = View.GONE
                titleView.visibility = View.GONE
                applyBackground(Color.BLACK, customBgPath, blackout = true)
                bodyView.text = ""
                footerView.text = ""
            }
            "LOGO" -> {
                logoView.visibility = View.VISIBLE
                titleView.visibility = View.VISIBLE
                applyBackground(bg, customBgPath, blackout = false)
                titleView.setTextColor(acc)
                bodyView.setTextColor(fg)
                titleView.text = "VESPER"
                bodyView.gravity = Gravity.CENTER
                bodyView.typeface = Typeface.SANS_SERIF
                bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                bodyView.text = "WORSHIP  •  REHEARSE  •  PRESENT"
                footerView.text = ""
            }
            "LIVE" -> {
                logoView.visibility = View.GONE
                applyBackground(bg, customBgPath, blackout = false)
                titleView.setTextColor(acc)
                bodyView.gravity = resolveGravity(textAlign)
                bodyView.typeface = resolveTypeface(fontFamily, fontWeight)
                bodyView.setLineSpacing(0f, lineMult)

                val isHymn = sourceKind.equals("HYMN", ignoreCase = true)
                val isTitleSlide = isHymn && currentPage == 0

                if (isTitleSlide) {
                    titleView.visibility = View.GONE
                    bodyView.setTextColor(acc)
                    bodyView.typeface = resolveTypeface(fontFamily, "bold")
                    bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, computeAutoFitSp(pageText, 48f * scale))
                    bodyView.text = pageText
                } else if (isHymn) {
                    // Lyrics-only slide: hide repeated title header!
                    titleView.visibility = View.GONE
                    bodyView.setTextColor(fg)
                    bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, computeAutoFitSp(pageText, 38f * scale))
                    bodyView.text = pageText
                } else {
                    titleView.visibility = View.VISIBLE
                    titleView.text = if (subtitle.isNotBlank()) "$title  •  $subtitle" else title
                    bodyView.setTextColor(fg)
                    bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, computeAutoFitSp(pageText, 35f * scale))
                    bodyView.text = pageText
                }
                footerView.text = pageInfo
            }
            else -> {
                logoView.visibility = View.VISIBLE
                titleView.visibility = View.VISIBLE
                applyBackground(bg, customBgPath, blackout = false)
                titleView.setTextColor(acc)
                bodyView.setTextColor(fg)
                titleView.text = "VESPER"
                bodyView.gravity = Gravity.CENTER
                bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                bodyView.text = "Standby — Ready for projection"
                footerView.text = "STANDBY"
            }
        }
    }
}
