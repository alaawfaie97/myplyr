package com.myplyr.mobile.compose

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Global edge-to-edge inset coordinator for secondary activities on targetSdk 35+.
 * Applies system-bar / cutout / IME insets to the root content view once per activity instance
 * and consumes insets so child views do not double-pad.
 */
object EdgeToEdgeHelper {

    data class PaddingBox(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    )

    data class InsetBox(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    )

    internal val EXCLUDED_ACTIVITY_NAMES: Set<String> = setOf(
        "MainActivity",
        "PlayerActivity",
        "MultiViewActivity",
        "DownloadsActivity",
        "SettingsActivity",
        "StremioDetailsActivity"
    )

    private val registered = AtomicBoolean(false)
    private val hookedRoots: MutableSet<View> = Collections.newSetFromMap(WeakHashMap())

    @JvmStatic
    fun register(application: Application?) {
        if (application == null) return
        if (!registered.compareAndSet(false, true)) return

        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}

            override fun onActivityStarted(activity: Activity) {
                applyIfEligible(activity)
            }

            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /**
     * Pure-JVM routing predicate: returns true if an activity class should receive root insets.
     */
    @JvmStatic
    fun shouldApplyEdgeToEdge(activityClassName: String?): Boolean {
        if (activityClassName.isNullOrBlank()) return false
        val simpleName = activityClassName.substringAfterLast('.').substringBefore('$')
        return simpleName.isNotEmpty() && !EXCLUDED_ACTIVITY_NAMES.contains(simpleName)
    }

    /**
     * Pure-JVM inset math: adds system bar/cutout insets on left/top/right and
     * `maxOf(systemAndCutout.bottom, ime.bottom)` on bottom to the initial root padding.
     */
    @JvmStatic
    fun computeRootInsets(
        base: PaddingBox,
        systemAndCutout: InsetBox,
        ime: InsetBox
    ): PaddingBox {
        return PaddingBox(
            left = base.left + maxOf(0, systemAndCutout.left),
            top = base.top + maxOf(0, systemAndCutout.top),
            right = base.right + maxOf(0, systemAndCutout.right),
            bottom = base.bottom + maxOf(0, systemAndCutout.bottom, ime.bottom)
        )
    }

    private fun applyIfEligible(activity: Activity) {
        if (!shouldApplyEdgeToEdge(activity.javaClass.name)) {
            return
        }
        val contentContainer = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val contentRoot = contentContainer.getChildAt(0) ?: return
        if (contentRoot is androidx.compose.ui.platform.ComposeView) {
            return
        }
        if (!hookedRoots.add(contentRoot)) {
            return
        }

        val base = PaddingBox(
            left = contentRoot.paddingLeft,
            top = contentRoot.paddingTop,
            right = contentRoot.paddingRight,
            bottom = contentRoot.paddingBottom
        )

        ViewCompat.setOnApplyWindowInsetsListener(contentRoot) { v, insets ->
            val sysBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val imeBars = insets.getInsets(WindowInsetsCompat.Type.ime())
            val resolved = computeRootInsets(
                base = base,
                systemAndCutout = InsetBox(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom),
                ime = InsetBox(imeBars.left, imeBars.top, imeBars.right, imeBars.bottom)
            )
            if (v.paddingLeft != resolved.left ||
                v.paddingTop != resolved.top ||
                v.paddingRight != resolved.right ||
                v.paddingBottom != resolved.bottom
            ) {
                v.setPadding(resolved.left, resolved.top, resolved.right, resolved.bottom)
            }
            WindowInsetsCompat.CONSUMED
        }

        if (contentRoot.isAttachedToWindow) {
            ViewCompat.requestApplyInsets(contentRoot)
        }
    }
}
