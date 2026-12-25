@file:Suppress("UNUSED_PARAMETER", "unused")
package androidx.work

import android.content.Context
import java.util.concurrent.TimeUnit

class WorkerParameters
abstract class ListenableWorker(val applicationContext: Context, params: WorkerParameters) {
    val inputData: Data get() = TODO()
    val runAttemptCount: Int get() = 0
    val isStopped: Boolean get() = false
    abstract class Result { companion object { fun success(): Result = TODO(); fun retry(): Result = TODO(); fun failure(): Result = TODO() } }
}
abstract class CoroutineWorker(context: Context, params: WorkerParameters) : ListenableWorker(context, params) {
    // Mirrors the nested name that subclasses see through Java inheritance in the real library.
    abstract suspend fun doWork(): Result
}
class Data { fun getBoolean(key: String, default: Boolean): Boolean = default; fun getLong(key: String, default: Long): Long = default; fun getString(key: String): String? = null }
fun workDataOf(vararg pairs: Pair<String, Any?>): Data = TODO()
enum class NetworkType { NOT_REQUIRED, CONNECTED, UNMETERED }
enum class ExistingWorkPolicy { REPLACE, KEEP, APPEND, APPEND_OR_REPLACE }
class Constraints { class Builder { fun setRequiredNetworkType(type: NetworkType) = this; fun build(): Constraints = TODO() } }
class OneTimeWorkRequest { class Builder {
    fun setInitialDelay(duration: Long, unit: TimeUnit) = this
    fun setInputData(data: Data) = this
    fun setConstraints(constraints: Constraints) = this
    fun addTag(tag: String) = this
    fun build(): OneTimeWorkRequest = TODO()
} }
inline fun <reified W : ListenableWorker> OneTimeWorkRequestBuilder(): OneTimeWorkRequest.Builder = TODO()
interface Operation { val result: java.util.concurrent.Future<Any> }
abstract class WorkManager {
    abstract fun enqueueUniqueWork(name: String, policy: ExistingWorkPolicy, request: OneTimeWorkRequest): Operation
    abstract fun cancelUniqueWork(name: String): Operation
    abstract fun cancelAllWork(): Operation
    companion object { fun getInstance(context: Context): WorkManager = TODO() }
}
