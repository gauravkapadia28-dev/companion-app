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

    /** Diagnostic timing. Null and nothing recorded unless a trace run is measuring an open picker. */
    fun begin(name: String): ProbeSpan?
    fun end(span: ProbeSpan?)
    fun count(name: String)
    /** The picker has composed everything, including what followed its first frame. */
    fun full()
}

internal class ProbeSpan(val name: String, val startNs: Long, val cpuNs: Long)

/** Time [block] under [name]. Release builds have no probe, so this is only [block]. Never wrap composables. */
internal inline fun <T> EditorProbe?.timed(name: String, block: () -> T): T {
    val span = this?.begin(name)
    try {
        return block()
    } finally {
        this?.end(span)
    }
}

internal val LocalEditorProbe = staticCompositionLocalOf<EditorProbe?> { null }
