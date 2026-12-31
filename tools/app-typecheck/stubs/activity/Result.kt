@file:Suppress("UNUSED_PARAMETER", "unused")
package androidx.activity.result

import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia

abstract class ActivityResultLauncher<I> { abstract fun launch(input: I) }
class PickVisualMediaRequest
fun PickVisualMediaRequest(
    mediaType: PickVisualMedia.VisualMediaType = PickVisualMedia.ImageAndVideo,
): PickVisualMediaRequest = TODO()
class ActivityResult(val resultCode: Int, val data: android.content.Intent?)
