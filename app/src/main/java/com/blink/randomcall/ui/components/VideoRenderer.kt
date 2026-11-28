package com.blink.randomcall.ui.components

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.webrtc.SurfaceViewRenderer

@Composable
fun VideoSurface(
    modifier: Modifier = Modifier,
    onReady: (SurfaceViewRenderer) -> Unit
) {
    val rendererHolder = remember { arrayOfNulls<SurfaceViewRenderer>(1) }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            FrameLayout(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                val renderer = SurfaceViewRenderer(context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                }
                addView(renderer)
                rendererHolder[0] = renderer
                onReady(renderer)
            }
        }
    )

    DisposableEffect(Unit) {
        onDispose {
            rendererHolder[0]?.release()
            rendererHolder[0] = null
        }
    }
}
