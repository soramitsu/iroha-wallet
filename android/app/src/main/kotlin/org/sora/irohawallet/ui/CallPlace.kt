package org.sora.irohawallet.ui

import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Where the one view of a call is. A web view works only inside a window, and a call is made
 * ready before its screen is shown and goes on while others are. So the view rests in a corner
 * of the shell whenever no screen shows the picture.
 */
class CallPlace {
    private var corner: FrameLayout? = null
    private var picture: FrameLayout? = null

    fun enter(frame: FrameLayout, view: View, isCorner: Boolean) {
        if (isCorner) corner = frame else picture = frame
        move(view)
    }

    fun leave(frame: FrameLayout, view: View) {
        if (corner === frame) corner = null
        if (picture === frame) picture = null
        if (view.parent === frame) move(view)
    }

    private fun move(view: View) {
        val target = picture ?: corner
        if (view.parent === target) return
        (view.parent as? ViewGroup)?.removeView(view)
        target?.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }
}

@Composable
fun CallPicture(view: View, place: CallPlace, modifier: Modifier, isCorner: Boolean = false) = AndroidView(
    { context -> FrameLayout(context).also { place.enter(it, view, isCorner) } },
    modifier,
    onRelease = { place.leave(it, view) },
)
