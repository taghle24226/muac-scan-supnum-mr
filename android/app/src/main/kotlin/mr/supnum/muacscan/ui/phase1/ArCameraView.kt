package mr.supnum.muacscan.ui.phase1

import android.app.Activity
import android.opengl.GLSurfaceView
import android.os.Build
import android.view.Surface
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import mr.supnum.muacscan.ar.ArRenderer
import mr.supnum.muacscan.ar.ArSessionController

/**
 * ARCore camera preview. The session lives exactly as long as this composable: it is resumed
 * and paused with the lifecycle and closed when the screen is left (§3 battery requirement).
 */
@Composable
fun ArCameraView(controller: ArSessionController, renderer: ArRenderer, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = LocalActivity.current ?: error("AR screens need an Activity")
    val lifecycleOwner = LocalLifecycleOwner.current
    val glView = remember {
        GLSurfaceView(context).apply {
            keepScreenOn = true
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            setWillNotDraw(false)
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    controller.resume(activity)
                    glView.onResume()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    glView.onPause()
                    controller.pause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            glView.onPause()
            controller.pause()
            controller.close()
        }
    }
    AndroidView(factory = { glView }, modifier = modifier)
}

@Suppress("DEPRECATION")
fun displayRotation(activity: Activity): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) activity.display?.rotation ?: Surface.ROTATION_0
    else activity.windowManager.defaultDisplay.rotation
