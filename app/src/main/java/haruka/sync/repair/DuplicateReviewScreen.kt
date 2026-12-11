package haruka.sync.repair

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.data.backup.create.BackupCreator
import haruka.i18n.HR
import kotlinx.serialization.Serializable
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import tachiyomi.domain.manga.model.Manga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

@Serializable
data object DuplicateReviewScreen : NavKey {
    @Composable
    fun Content() {
        val navigator = LocalNavigator.current
        val viewModel = metroViewModel<DuplicateReviewViewModel>()
        val state by viewModel.state.collectAsStateWithLifecycle()
        var showOtherMatches by rememberSaveable { mutableStateOf(false) }
        var confirm by rememberSaveable { mutableStateOf(false) }
        val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/*")) {
            if (it != null) viewModel.apply(it)
        }
        BackHandler(state.busy) {}

        val scan = state.scan
        val matching = scan?.pairs.orEmpty().filter { it.matchingChapters }
        val other = scan?.pairs.orEmpty().filterNot { it.matchingChapters }
        val crossSource = scan?.crossSource.orEmpty()
        val canApply = scan?.canApply == true && !state.busy
        val larger = scan?.largerGroups.orEmpty()

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(HR.strings.repair_duplicates),
                    navigateUp = {
                        navigator.pop()
                        Unit
                    }.takeUnless { state.busy },
                    scrollBehavior = scrollBehavior,
                )
            },
            bottomBar = {
                if (state.selected.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.End) {
                        Button(onClick = { confirm = true }, enabled = !state.busy) {
                            Text(stringResource(HR.strings.repair_review_selection, state.selected.size))
                        }
                    }
                }
            },
        ) { padding ->
            LazyColumn(contentPadding = padding) {
                if (state.busy) {
                    item { ReviewNote(stringResource(HR.strings.repair_working)) }
                }
                if (state.failed) {
                    item {
                        ReviewNote(stringResource(HR.strings.repair_failed))
                        TextButton(onClick = viewModel::refresh) { Text(stringResource(HR.strings.repair_scan_again)) }
                    }
                }
                state.result?.let { result ->
                    item { ReviewNote(stringResource(HR.strings.repair_result, result.removed, result.skipped)) }
                }
                if (scan != null) {
                    item {
                        Row(
                            Modifier.padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = !showOtherMatches,
                                onClick = { showOtherMatches = false },
                                label = { Text(stringResource(HR.strings.repair_matching, matching.size)) },
                                enabled = !state.busy,
                            )
                            FilterChip(
                                selected = showOtherMatches,
                                onClick = { showOtherMatches = true },
                                label = {
                                    Text(
                                        stringResource(
                                            HR.strings.repair_other,
                                            other.size + larger.size + crossSource.size,
                                        ),
                                    )
                                },
                                enabled = !state.busy,
                            )
                        }
                    }
                    if (showOtherMatches) {
                        item { ReviewNote(stringResource(HR.strings.repair_other_summary)) }
                        items(other) { pair ->
                            ReviewOnly(pair.copies.map { it.manga to pair.source }) { navigator.push(MangaRoute(it)) }
                        }
                        items(larger) { group -> ReviewOnly(group) { navigator.push(MangaRoute(it)) } }
                        if (crossSource.isNotEmpty()) {
                            item { ReviewNote(stringResource(HR.strings.repair_cross_source)) }
                        }
                        items(crossSource) { group -> ReviewOnly(group) { navigator.push(MangaRoute(it)) } }
                    } else {
                        item { ReviewNote(stringResource(HR.strings.repair_matching_summary)) }
                        if (!scan.canApply) {
                            item { ReviewNote(stringResource(HR.strings.repair_sync_first)) }
                        }
                        if (matching.isNotEmpty()) {
                            item {
                                Row(Modifier.padding(horizontal = 8.dp)) {
                                    TextButton(onClick = viewModel::selectAll, enabled = canApply) {
                                        Text(stringResource(HR.strings.repair_select_suggested))
                                    }
                                    TextButton(
                                        onClick = viewModel::clear,
                                        enabled = !state.busy && state.selected.isNotEmpty(),
                                    ) { Text(stringResource(HR.strings.repair_clear_selection)) }
                                }
                            }
                        }
                        items(matching, key = { it.id }) { pair ->
                            Column(Modifier.padding(vertical = 8.dp).selectableGroup()) {
                                ReviewTitle(pair.copies.first().manga.title, pair.source)
                                pair.copies.forEach { copy ->
                                    val selected = state.selected[pair.id] == copy.manga.id
                                    Row(
                                        Modifier.fillMaxWidth().selectable(
                                            selected = selected,
                                            enabled = canApply,
                                            role = Role.RadioButton,
                                            onClick = { viewModel.choose(pair, copy.manga.id) },
                                        ).padding(horizontal = 16.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(selected = selected, onClick = null)
                                        Column(Modifier.padding(start = 12.dp)) {
                                            Text(copy.manga.url, style = MaterialTheme.typography.bodyMedium)
                                            Text(
                                                stringResource(
                                                    HR.strings.repair_copy_details,
                                                    copy.readCount,
                                                    copy.chapterCount,
                                                    copy.downloadCount,
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                            if (copy.categories.isNotEmpty()) {
                                                Text(
                                                    copy.categories.joinToString(),
                                                    style = MaterialTheme.typography.bodySmall,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
        if (confirm) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text(stringResource(HR.strings.repair_review_selection, state.selected.size)) },
                text = { Text(stringResource(HR.strings.repair_confirmation)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirm = false
                            backup.launch(BackupCreator.getFilename())
                        },
                    ) { Text(stringResource(HR.strings.repair_backup_apply)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirm = false }) { Text(stringResource(MR.strings.action_cancel)) }
                },
            )
        }
    }
}

@Composable
private fun ReviewTitle(title: String, source: String? = null) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (source != null) Text(source, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ReviewNote(message: String) {
    Text(message, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ReviewOnly(group: List<Pair<Manga, String>>, open: (Long) -> Unit) {
    Column(Modifier.padding(vertical = 8.dp)) {
        ReviewTitle(group.first().first.title)
        group.forEach { (manga, source) ->
            Column(Modifier.fillMaxWidth().clickable { open(manga.id) }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(source, style = MaterialTheme.typography.bodyMedium)
                Text(manga.url, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    HorizontalDivider()
}
