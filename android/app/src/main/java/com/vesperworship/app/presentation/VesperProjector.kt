package com.vesperworship.app.presentation

import androidx.core.content.ContextCompat
import com.vesperworship.app.R

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors

class VesperProjector(context: Context, display: Display) : Presentation(context, display) {
    private lateinit var root: LinearLayout
    private lateinit var logoView: ImageView
    private lateinit var titleView: TextView
    private lateinit var bodyView: TextView
    private var cachedBgPath: String = ""
    private var pendingBgPath: String = ""
    private var bgLoadGen: Int = 0
    private var lastBlackout: Boolean = false
    private var cachedBgBitmap: Bitmap? = null
    private var cachedBgDrawable: LayerDrawable? = null
    private var emblemBitmap: Bitmap? = null
    private val bgExecutor = Executors.newSingleThreadExecutor()

    private fun applyBackground(bgColor: Int, customBgPath: String, blackout: Boolean) {
        lastBlackout = blackout
        if (blackout) {
            root.setBackgroundColor(Color.BLACK)
            return
        }
        if (customBgPath.isNotBlank()) {
            val d = cachedBgDrawable
            if (customBgPath == cachedBgPath && d != null) {
                root.background = d
                return
            }
            root.setBackgroundColor(bgColor)
            if (customBgPath != pendingBgPath) {
                pendingBgPath = customBgPath
                val gen = ++bgLoadGen
                val targetPath = customBgPath
                runCatching {
                    bgExecutor.execute {
                        val bmp = runCatching {
                            val f = File(targetPath)
                            if (!f.exists()) null else {
                                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeFile(f.absolutePath, bounds)
                                var sample = 1
                                val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
                                while (maxDim / sample > 1920) sample *= 2
                                val opts = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
                                BitmapFactory.decodeFile(f.absolutePath, opts)
                            }
                        }.getOrNull()
                        val posted = ::root.isInitialized && root.post {
                            if (gen != bgLoadGen || !isShowing) {
                                bmp?.takeIf { !it.isRecycled }?.recycle()
                                return@post
                            }
                            if (bmp != null) {
                                val prevBmp = cachedBgBitmap
                                cachedBgBitmap = bmp
                                cachedBgPath = targetPath
                                val drawable = LayerDrawable(
                                    arrayOf(
                                        BitmapDrawable(context.resources, bmp),
                                        ColorDrawable(Color.parseColor("#8806090E"))
                                    )
                                )
                                cachedBgDrawable = drawable
                                if (!lastBlackout) {
                                    root.background = drawable
                                }
                                if (prevBmp != null && prevBmp !== bmp && !prevBmp.isRecycled) {
                                    prevBmp.recycle()
                                }
                            }
                        }
                        if (!posted) {
                            bmp?.takeIf { !it.isRecycled }?.recycle()
                        }
                    }
                }
            }
            return
        } else if (cachedBgPath.isNotEmpty() || pendingBgPath.isNotEmpty() || cachedBgDrawable != null) {
            bgLoadGen++
            pendingBgPath = ""
            root.setBackgroundColor(bgColor)
            cachedBgPath = ""
            cachedBgDrawable = null
            cachedBgBitmap?.takeIf { !it.isRecycled }?.recycle()
            cachedBgBitmap = null
            return
        }
        root.setBackgroundColor(bgColor)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dm = context.resources.displayMetrics
        val padX = (dm.widthPixels * 0.06f).toInt().coerceIn(48, 140)
        val padY = (dm.heightPixels * 0.055f).toInt().coerceIn(32, 96)

        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B0E11"))
            setPadding(padX, padY, padX, padY)
        }
        val emblemBmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            val clipPath = Path().apply {
                addRoundRect(RectF(4f, 4f, 252f, 252f), 56f, 56f, Path.Direction.CW)
            }
            c.save()
            c.clipPath(clipPath)
            ContextCompat.getDrawable(context, R.drawable.ic_launcher_background)?.apply {
                setBounds(0, 0, 256, 256)
                draw(c)
            }
            ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground)?.apply {
                setBounds(0, 0, 256, 256)
                draw(c)
            }
            c.restore()
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f
                color = Color.parseColor("#473B6AC9")
            }
            c.drawRoundRect(RectF(4f, 4f, 252f, 252f), 56f, 56f, borderPaint)
        }
        emblemBitmap = emblemBmp
        logoView = ImageView(context).apply {
            setImageBitmap(emblemBmp)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val px = (dm.heightPixels * 0.16f).toInt().coerceIn(96, 220)
            layoutParams = LinearLayout.LayoutParams(px, px).apply { bottomMargin = 24 }
            visibility = View.GONE
        }
        titleView = TextView(context).apply {
            setTextColor(Color.parseColor("#D4A359"))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            text = "VESPER"
            setPadding(0, 0, 0, (dm.heightPixels * 0.024f).toInt().coerceIn(14, 36))
        }
        bodyView = TextView(context).apply {
            setTextColor(Color.parseColor("#F5F2EB"))
            typeface = Typeface.SERIF
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            text = "Standby — Ready for projection"
        }
        root.addView(logoView)
        root.addView(titleView)
        root.addView(bodyView)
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

    private fun measureTextHeightPx(
        text: String,
        textSizePx: Float,
        typeface: Typeface,
        widthPx: Int,
        lineMult: Float
    ): Int {
        if (text.isBlank() || widthPx <= 0) return 0
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = textSizePx
            this.typeface = typeface
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            StaticLayout.Builder.obtain(text, 0, text.length, tp, widthPx)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, lineMult)
                .setIncludePad(true)
                .build()
                .height
        } else {
            @Suppress("DEPRECATION")
            StaticLayout(text, tp, widthPx, Layout.Alignment.ALIGN_CENTER, lineMult, 0f, true).height
        }
    }

    private fun applyFittedSizes(
        showTitle: Boolean,
        titleText: String,
        bodyText: String,
        desiredTitlePx: Float,
        desiredBodyPx: Float,
        bodyTypeface: Typeface,
        lineMult: Float
    ) {
        val dm = context.resources.displayMetrics
        val availW = (if (root.width > 0) root.width else dm.widthPixels) - root.paddingLeft - root.paddingRight
        val availH = ((if (root.height > 0) root.height else dm.heightPixels) - root.paddingTop - root.paddingBottom) * 0.94f
        val titleTf = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val titleGap = if (showTitle) titleView.paddingBottom else 0

        val minBodyPx = (dm.heightPixels * 0.022f).coerceAtLeast(16f)
        val minTitlePx = (dm.heightPixels * 0.018f).coerceAtLeast(14f)

        fun fits(mult: Float): Boolean {
            val tTry = (desiredTitlePx * mult).coerceAtLeast(minTitlePx)
            val bTry = (desiredBodyPx * mult).coerceAtLeast(minBodyPx)
            val tH = if (showTitle) measureTextHeightPx(titleText, tTry, titleTf, availW, 1.15f) + titleGap else 0
            val bH = measureTextHeightPx(bodyText, bTry, bodyTypeface, availW, lineMult)
            return (tH + bH) <= availH
        }

        val bestMult = if (fits(1f)) {
            1f
        } else {
            var lo = 0.25f
            var hi = 1f
            var best = 0.25f
            for (i in 0 until 12) {
                val mid = (lo + hi) * 0.5f
                if (fits(mid)) {
                    best = mid
                    lo = mid
                } else {
                    hi = mid
                }
            }
            best
        }

        val tPx = (desiredTitlePx * bestMult).coerceAtLeast(minTitlePx)
        val bPx = (desiredBodyPx * bestMult).coerceAtLeast(minBodyPx)
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_PX, tPx)
        bodyView.setTextSize(TypedValue.COMPLEX_UNIT_PX, bPx)
    }

    fun render(
        status: String,
        themeId: String,
        title: String,
        subtitle: String,
        pageText: String,
        @Suppress("UNUSED_PARAMETER") pageInfo: String,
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
        val dm = context.resources.displayMetrics
        val vh = (if (root.height > 0) root.height else dm.heightPixels).coerceAtLeast(320).toFloat()
        val (bg, fg, acc) = themeColors(themeId)
        val scale = scalePercent.coerceIn(70, 160) / 100f
        val lineMult = lineSpacingPct.coerceIn(105, 190) / 100f

        when (status) {
            "BLACKOUT" -> {
                logoView.visibility = View.GONE
                titleView.visibility = View.GONE
                applyBackground(Color.BLACK, customBgPath, blackout = true)
                bodyView.text = ""
            }
            "LOGO" -> {
                logoView.visibility = View.VISIBLE
                titleView.visibility = View.VISIBLE
                applyBackground(bg, customBgPath, blackout = false)
                titleView.setTextColor(acc)
                titleView.gravity = Gravity.CENTER
                titleView.setTextSize(TypedValue.COMPLEX_UNIT_PX, vh * 0.055f)
                bodyView.setTextColor(fg)
                titleView.text = "VESPER"
                bodyView.gravity = Gravity.CENTER
                bodyView.typeface = Typeface.SANS_SERIF
                bodyView.setTextSize(TypedValue.COMPLEX_UNIT_PX, vh * 0.032f)
                bodyView.text = "WORSHIP  •  REHEARSE  •  PRESENT"
            }
            "LIVE" -> {
                logoView.visibility = View.GONE
                applyBackground(bg, customBgPath, blackout = false)
                val alignGravity = resolveGravity(textAlign)
                titleView.setTextColor(acc)
                titleView.gravity = alignGravity
                bodyView.gravity = alignGravity
                val bodyTf = resolveTypeface(fontFamily, fontWeight)
                bodyView.typeface = bodyTf
                bodyView.setLineSpacing(0f, lineMult)

                val sk = sourceKind.uppercase()
                val isHymn = sk == "HYMN" || sk == "SERMON"
                val isSermonSlide = sk == "SERMON_SLIDE"
                val isTitleSlide = (isHymn && currentPage == 0) || (isSermonSlide && pageText.isBlank() && title.isNotBlank())

                when {
                    isTitleSlide -> {
                        titleView.visibility = View.GONE
                        val boldTf = resolveTypeface(fontFamily, "bold")
                        bodyView.setTextColor(acc)
                        bodyView.typeface = boldTf
                        val displayText = pageText.ifBlank { title }
                        bodyView.text = displayText
                        applyFittedSizes(
                            showTitle = false,
                            titleText = "",
                            bodyText = displayText,
                            desiredTitlePx = vh * 0.044f * scale,
                            desiredBodyPx = vh * 0.080f * scale,
                            bodyTypeface = boldTf,
                            lineMult = lineMult
                        )
                    }
                    isSermonSlide -> {
                        val heading = title.trim()
                        val showHeading = heading.isNotBlank()
                        titleView.visibility = if (showHeading) View.VISIBLE else View.GONE
                        titleView.text = heading
                        bodyView.setTextColor(fg)
                        bodyView.text = pageText
                        applyFittedSizes(
                            showTitle = showHeading,
                            titleText = heading,
                            bodyText = pageText,
                            desiredTitlePx = vh * 0.044f * scale,
                            desiredBodyPx = vh * 0.072f * scale,
                            bodyTypeface = bodyTf,
                            lineMult = lineMult
                        )
                    }
                    isHymn -> {
                        titleView.visibility = View.GONE
                        bodyView.setTextColor(fg)
                        bodyView.text = pageText
                        applyFittedSizes(
                            showTitle = false,
                            titleText = "",
                            bodyText = pageText,
                            desiredTitlePx = vh * 0.042f * scale,
                            desiredBodyPx = vh * 0.076f * scale,
                            bodyTypeface = bodyTf,
                            lineMult = lineMult
                        )
                    }
                    else -> {
                        val headerText = if (subtitle.isNotBlank()) "$title  •  $subtitle" else title
                        titleView.visibility = View.VISIBLE
                        titleView.text = headerText
                        bodyView.setTextColor(fg)
                        bodyView.text = pageText
                        applyFittedSizes(
                            showTitle = true,
                            titleText = headerText,
                            bodyText = pageText,
                            desiredTitlePx = vh * 0.042f * scale,
                            desiredBodyPx = vh * 0.070f * scale,
                            bodyTypeface = bodyTf,
                            lineMult = lineMult
                        )
                    }
                }
            }
            else -> {
                logoView.visibility = View.VISIBLE
                titleView.visibility = View.VISIBLE
                applyBackground(bg, customBgPath, blackout = false)
                titleView.setTextColor(acc)
                titleView.gravity = Gravity.CENTER
                titleView.setTextSize(TypedValue.COMPLEX_UNIT_PX, vh * 0.050f)
                bodyView.setTextColor(fg)
                titleView.text = "VESPER"
                bodyView.gravity = Gravity.CENTER
                bodyView.typeface = Typeface.SERIF
                bodyView.setTextSize(TypedValue.COMPLEX_UNIT_PX, vh * 0.040f)
                bodyView.text = "Standby — Ready for projection"
            }
        }
    }

    override fun onStop() {
        bgLoadGen++
        pendingBgPath = ""
        runCatching { bgExecutor.shutdownNow() }
        if (::root.isInitialized) {
            root.background = null
        }
        if (::logoView.isInitialized) {
            logoView.setImageDrawable(null)
        }
        cachedBgDrawable = null
        cachedBgPath = ""
        cachedBgBitmap?.takeIf { !it.isRecycled }?.recycle()
        cachedBgBitmap = null
        emblemBitmap?.takeIf { !it.isRecycled }?.recycle()
        emblemBitmap = null
        super.onStop()
    }
}
