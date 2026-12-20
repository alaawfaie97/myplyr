package com.myplyr.mobile.compose

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.myplyr.mobile.SettingsStore

/**
 * Shared Compose host for Material 3 [BottomSheetDialog] sheets callable cleanly from Java or Kotlin.
 */
object ComposeSheetHost {

    @JvmStatic
    @JvmOverloads
    fun showBottomSheet(
        context: Context,
        themeId: String = SettingsStore(context).appTheme,
        cancelable: Boolean = true,
        maxWidthDp: Int = 620,
        content: @Composable (dialog: BottomSheetDialog) -> Unit
    ): BottomSheetDialog {
        val resolvedTheme = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId)
        val dialog = BottomSheetDialog(context)
        dialog.setCancelable(cancelable)
        val composeView = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                MyPlyrComposeTheme(themeId = resolvedTheme) {
                    content(dialog)
                }
            }
        }
        dialog.setContentView(composeView)
        attachViewTreeOwners(dialog, composeView, context)
        configureDialogWindow(dialog, resolvedTheme)
        clearSheetWrapperInsets(dialog)

        dialog.setOnShowListener {
            clearSheetWrapperInsets(dialog)
            val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            if (sheet != null) {
                sheet.setBackgroundColor(AndroidColor.TRANSPARENT)
                try {
                    BottomSheetBehavior.from(sheet).apply {
                        state = BottomSheetBehavior.STATE_EXPANDED
                        skipCollapsed = true
                        if (maxWidthDp > 0) {
                            val density = context.resources.displayMetrics.density
                            maxWidth = (maxWidthDp * density).toInt()
                        }
                    }
                } catch (_: Throwable) {
                }
            }
            composeView.requestApplyInsets()
        }
        dialog.show()
        return dialog
    }

    private fun clearSheetWrapperInsets(dialog: BottomSheetDialog) {
        try {
            val container = dialog.findViewById<View>(com.google.android.material.R.id.container)
            val coordinator = dialog.findViewById<View>(com.google.android.material.R.id.coordinator)
            val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            listOfNotNull(container, coordinator, sheet).forEach { wrapper ->
                wrapper.fitsSystemWindows = false
                wrapper.setPadding(0, 0, 0, 0)
                ViewCompat.setOnApplyWindowInsetsListener(wrapper) { v, insets ->
                    v.setPadding(0, 0, 0, 0)
                    insets
                }
            }
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    fun configureDialogWindow(dialog: BottomSheetDialog, themeId: String) {
        val window = dialog.window ?: return
        try {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            @Suppress("DEPRECATION")
            run {
                window.navigationBarColor = AndroidColor.TRANSPARENT
                window.statusBarColor = AndroidColor.TRANSPARENT
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
            val isLight = SettingsStore.isLightTheme(MyPlyrComposeThemeDefaults.normalizeThemeId(themeId))
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightNavigationBars = isLight
            controller.isAppearanceLightStatusBars = isLight
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    fun attachViewTreeOwners(
        dialog: BottomSheetDialog,
        composeView: ComposeView,
        context: Context
    ) {
        val hostActivity = context.findActivity()
        val lifecycleOwner = (dialog as? LifecycleOwner)
            ?: (hostActivity as? LifecycleOwner)
            ?: (context as? LifecycleOwner)
        val savedStateOwner = (dialog as? SavedStateRegistryOwner)
            ?: (hostActivity as? SavedStateRegistryOwner)
            ?: (context as? SavedStateRegistryOwner)
        val viewModelStoreOwner = (hostActivity as? ViewModelStoreOwner)
            ?: (context as? ViewModelStoreOwner)

        val targets = listOfNotNull(dialog.window?.decorView, composeView)
        for (target in targets) {
            if (lifecycleOwner != null && target.findViewTreeLifecycleOwner() == null) {
                target.setViewTreeLifecycleOwner(lifecycleOwner)
            }
            if (savedStateOwner != null && target.findViewTreeSavedStateRegistryOwner() == null) {
                target.setViewTreeSavedStateRegistryOwner(savedStateOwner)
            }
            if (viewModelStoreOwner != null && target.findViewTreeViewModelStoreOwner() == null) {
                target.setViewTreeViewModelStoreOwner(viewModelStoreOwner)
            }
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext?.findActivity()
        else -> null
    }
}
