@file:Suppress("UNUSED_PARAMETER", "unused")
package androidx.activity.result.contract

import android.net.Uri
import androidx.activity.result.ActivityResult
import androidx.activity.result.PickVisualMediaRequest

abstract class ActivityResultContract<I, O>
class ActivityResultContracts private constructor() {
    class StartActivityForResult : ActivityResultContract<android.content.Intent, ActivityResult>()
    class RequestPermission : ActivityResultContract<String, Boolean>()
    class CreateDocument(mimeType: String) : ActivityResultContract<String, Uri?>()
    class OpenDocument : ActivityResultContract<Array<String>, Uri?>()
    class GetContent : ActivityResultContract<String, Uri?>()
    class PickVisualMedia : ActivityResultContract<PickVisualMediaRequest, Uri?>() {
        sealed interface VisualMediaType
        object ImageOnly : VisualMediaType
        object ImageAndVideo : VisualMediaType
    }
}
