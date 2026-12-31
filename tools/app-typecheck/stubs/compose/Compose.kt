@file:Suppress("unused")
package androidx.compose.ui.platform

val LocalContext: androidx.compose.runtime.ProvidableCompositionLocal<android.content.Context> =
    androidx.compose.runtime.staticCompositionLocalOf { TODO() }
val LocalConfiguration: androidx.compose.runtime.ProvidableCompositionLocal<android.content.res.Configuration> =
    androidx.compose.runtime.staticCompositionLocalOf { TODO() }
val LocalView: androidx.compose.runtime.ProvidableCompositionLocal<android.view.View> =
    androidx.compose.runtime.staticCompositionLocalOf { TODO() }
