package haruka.sync.repair

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class DuplicateReviewViewModel(private val repair: LibraryDuplicateRepair) : ViewModel() {
    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() = run { copy(scan = repair.scan(), selected = emptyMap(), result = null) }

    fun selectAll() {
        mutableState.update {
            it.copy(
                selected = it.scan?.pairs.orEmpty().filter(DuplicatePair::matchingChapters)
                    .associate { pair -> pair.id to pair.suggestedKeeper() },
            )
        }
    }

    fun clear() = mutableState.update { it.copy(selected = emptyMap()) }

    fun choose(pair: DuplicatePair, keepId: Long) {
        if (!pair.matchingChapters) return
        mutableState.update { state ->
            val selected = if (state.selected[pair.id] == keepId) {
                state.selected - pair.id
            } else {
                state.selected + (pair.id to keepId)
            }
            state.copy(selected = selected)
        }
    }

    fun apply(uri: Uri) {
        val state = mutableState.value
        val choices = state.scan?.pairs.orEmpty().mapNotNull { pair ->
            state.selected[pair.id]?.let(pair::choose)
        }
        if (choices.isEmpty()) return
        run {
            val result = repair.repair(uri, choices)
            copy(scan = repair.scan(), selected = emptyMap(), result = result)
        }
    }

    private fun run(action: suspend State.() -> State) {
        val state = mutableState.value
        if (state.busy) return
        mutableState.value = state.copy(busy = true, failed = false)
        viewModelScope.launch {
            mutableState.value = try {
                state.action().copy(busy = false, failed = false)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                state.copy(busy = false, failed = true, selected = emptyMap())
            }
        }
    }

    data class State(
        val scan: DuplicateScan? = null,
        val selected: Map<Long, Long> = emptyMap(),
        val result: RepairResult? = null,
        val busy: Boolean = false,
        val failed: Boolean = false,
    )
}
