@file:Suppress("UNUSED_PARAMETER", "unused")
package androidx.activity

import android.app.Activity
import androidx.lifecycle.LifecycleOwner

open class ComponentActivity : Activity(), LifecycleOwner {
    override val lifecycle: androidx.lifecycle.Lifecycle get() = TODO()
}
fun ComponentActivity.enableEdgeToEdge() {}
