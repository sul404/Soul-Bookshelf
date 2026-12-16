package com.example.myapplication

import android.content.Context
import android.graphics.*
import android.view.*
import kotlin.math.abs

/** Vertical movement belongs to the document even when every page is magnified. */
class ZoomPageView(context: Context) : View(context) {
    private var bitmap: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var invertedColors = false
    private val destination = RectF()
    private var zoom = 1f
    private var pan = 0f
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var pinching = false
    private var horizontal = false
    var onTap: () -> Unit = {}
    var onSwipe: ((Boolean) -> Unit)? = null
    var onZoom: (Float) -> Unit = {}
    var onPan: (Float) -> Unit = {}
    private val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean { pinching = true; parent.requestDisallowInterceptTouchEvent(true); return true }
        override fun onScale(detector: ScaleGestureDetector): Boolean { onZoom((zoom * detector.scaleFactor).coerceIn(1f, 5f)); return true }
    })
    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onDoubleTap(e: MotionEvent): Boolean { onZoom(1f); onPan(0f); return true }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { performClick(); onTap(); return true }
        override fun onFling(a: MotionEvent?, b: MotionEvent, vx: Float, vy: Float): Boolean {
            if (!pinching && zoom == 1f && a != null && abs(b.x-a.x) > 60 && abs(vx) > abs(vy)) { onSwipe?.invoke(b.x < a.x); return true }; return false
        }
    })
    init { gestures.setIsLongpressEnabled(false) }
    fun bind(value: Bitmap?, inverted: Boolean, magnification: Float, horizontalPan: Float) {
        val boundedPan = horizontalPan.coerceIn(-1f, 1f)
        if (bitmap === value && zoom == magnification && pan == boundedPan && invertedColors == inverted) return
        val filterChanged = invertedColors != inverted
        bitmap = value; zoom = magnification; pan = boundedPan; invertedColors = inverted
        if (filterChanged) paint.colorFilter = if (inverted) ColorMatrixColorFilter(ColorMatrix(floatArrayOf(-1f,0f,0f,0f,255f,0f,-1f,0f,0f,255f,0f,0f,-1f,0f,255f,0f,0f,0f,1f,0f))) else null
        invalidate()
    }
    private fun imageBounds(): RectF { val extra = width * (zoom-1); val left = -extra/2 + pan*extra/2; destination.set(left,0f,left+width*zoom,height.toFloat()); return destination }
    override fun onDraw(canvas: Canvas) {
        bitmap?.let { canvas.drawBitmap(it, null, imageBounds(), paint) }
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { downX=event.x; downY=event.y;lastX=event.x; pinching=false;horizontal=false }
        if (event.pointerCount>1) parent.requestDisallowInterceptTouchEvent(true)
        scale.onTouchEvent(event); gestures.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_MOVE && !pinching) {
                if (abs(event.x-downX)>16 && abs(event.x-downX)>abs(event.y-downY)*1.3f) horizontal=true
                if (horizontal) { parent.requestDisallowInterceptTouchEvent(true); if (zoom>1f) onPan((pan+(event.x-lastX)/(width*(zoom-1)/2)).coerceIn(-1f,1f)) }
        }
        lastX=event.x
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            parent.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick();return true }
}
