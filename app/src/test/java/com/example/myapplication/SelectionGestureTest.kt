package com.example.myapplication

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.RectF
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class SelectionGestureTest {
    @Test fun verticalDragDoesNotLockParentWhileZoomed() {
        val activity=Robolectric.buildActivity(Activity::class.java).setup()
        var locked=false
        val parent=object:android.widget.FrameLayout(activity.get()) {
            override fun requestDisallowInterceptTouchEvent(disallow:Boolean) { locked=disallow;super.requestDisallowInterceptTouchEvent(disallow) }
        }
        val view=ZoomPageView(activity.get());parent.addView(view);activity.get().setContentView(parent)
        view.layout(0,0,400,1000);view.bind(null,false,3f,0f)
        val start=SystemClock.uptimeMillis()
        val down=MotionEvent.obtain(start,start,MotionEvent.ACTION_DOWN,100f,400f,0)
        val move=MotionEvent.obtain(start,start+30,MotionEvent.ACTION_MOVE,100f,200f,0)
        view.onTouchEvent(down);view.onTouchEvent(move)
        assertFalse(locked)
        val cancel=MotionEvent.obtain(start,start+40,MotionEvent.ACTION_CANCEL,100f,200f,0);view.onTouchEvent(cancel)
        down.recycle();move.recycle();cancel.recycle();activity.pause().stop().destroy()
    }
}
