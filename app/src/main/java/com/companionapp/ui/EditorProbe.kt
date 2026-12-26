package com.companionapp.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard

/** Optional instrumentation. Only the debug source set supplies an implementation. */
internal interface EditorProbe {
    val quote: Long?
    val measuringPicker: Boolean
    fun resume()
    fun tap(time: Long)

    /** Return true when the probe supplied the fields. The caller still owns the draft. */
    @Composable
    fun fields(app: CompanionApp, latest: () -> CharacterCard, onCard: (CharacterCard) -> Unit): Boolean
    @Composable
    fun search(): Modifier
    fun query()
    @Composable
    fun result(): Modifier
    @Composable
    fun option(id: String, checked: Boolean): Modifier
}

internal val LocalEditorProbe = staticCompositionLocalOf<EditorProbe?> { null }
