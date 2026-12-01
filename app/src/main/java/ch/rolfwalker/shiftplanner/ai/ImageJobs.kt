package ch.rolfwalker.shiftplanner.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Running image generations, held outside the screens so a generation (which can take over a minute) keeps going
 * when the user navigates away, and the progress shows again on return. All state is Compose state on the main thread.
 */
object ImageJobs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Types (uuid) currently being generated in the shift type editor. */
    val generating = mutableStateMapOf<String, Boolean>()
    /** Last error per type (uuid). */
    val errors = mutableStateMapOf<String, String>()

    var batchBusy by mutableStateOf(false)
        private set
    var batchProgress by mutableStateOf("")
        private set
    var batchMessage by mutableStateOf<String?>(null)

    /** Generates one image with OpenAI ([type] already carries the current scene / code inputs). */
    fun generate(type: ShiftType) {
        if (generating[type.uuid] == true) return
        generating[type.uuid] = true
        errors.remove(type.uuid)
        scope.launch {
            try {
                ShiftImageService.applyImported(OpenAIImageService.generate(type), type.uuid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors[type.uuid] = e.message ?: ImageFailedException().message.orEmpty()
            } finally {
                generating.remove(type.uuid)
            }
        }
    }

    /** "Alle Schichtbilder erzeugen": one after the other, stops at the first error. */
    fun generateAll() {
        if (batchBusy) return
        val types = Store.types
        if (types.isEmpty()) return
        batchBusy = true
        batchMessage = null
        scope.launch {
            try {
                for ((i, t) in types.withIndex()) {
                    batchProgress = "${i + 1}/${types.size} · ${t.code}"
                    try {
                        ShiftImageService.applyImported(OpenAIImageService.generate(t), t.uuid)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        batchMessage = e.message
                        break
                    }
                }
            } finally {
                batchBusy = false
                batchProgress = ""
            }
        }
    }
}
