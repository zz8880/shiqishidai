package com.shiqi.assistant.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.shiqi.assistant.R

class RegionSelectView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.region_stroke)
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.region_fill)
        style = Paint.Style.FILL
    }

    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x80000000.toInt()
        style = Paint.Style.FILL
    }

    private var startX = 0f
    private var startY = 0f
    private var endX = 0f
    private var endY = 0f
    private var isSelecting = false

    var selectedRegion: RectF? = null
        private set

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                endX = event.x
                endY = event.y
                isSelecting = true
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isSelecting) {
                    endX = event.x
                    endY = event.y
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (isSelecting) {
                    endX = event.x
                    endY = event.y
                    isSelecting = false
                    selectedRegion = RectF(
                        Math.min(startX, endX),
                        Math.min(startY, endY),
                        Math.max(startX, endX),
                        Math.max(startY, endY)
                    )
                    invalidate()
                }
                return true
            }
        }
        return false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val region = selectedRegion ?: return
        if (region.width() < 5 || region.height() < 5) return

        // Dim outside
        canvas.drawRect(0f, 0f, width.toFloat(), region.top, dimPaint)
        canvas.drawRect(0f, region.top, region.left, region.bottom, dimPaint)
        canvas.drawRect(region.right, region.top, width.toFloat(), region.bottom, dimPaint)
        canvas.drawRect(0f, region.bottom, width.toFloat(), height.toFloat(), dimPaint)

        // Fill
        canvas.drawRect(region, fillPaint)

        // Stroke
        canvas.drawRect(region, strokePaint)
    }
}
