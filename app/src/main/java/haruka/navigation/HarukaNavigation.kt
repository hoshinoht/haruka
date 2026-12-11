package haruka.navigation

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import haruka.chapter.dedup.ui.DedupSettingsScreen
import haruka.storage.StorageManagerScreen
import haruka.sync.repair.DuplicateReviewScreen
import haruka.sync.ui.SyncSettingsScreen
import haruka.updateerrors.UpdateErrorsScreen

object HarukaNavigation {
    fun register(entries: EntryProviderScope<NavKey>) = with(entries) {
        entry<DedupSettingsScreen> { DedupSettingsScreen.Content() }
        entry<StorageManagerScreen> { StorageManagerScreen.Content() }
        entry<SyncSettingsScreen> { SyncSettingsScreen.Content() }
        entry<DuplicateReviewScreen> { DuplicateReviewScreen.Content() }
        entry<UpdateErrorsScreen> { UpdateErrorsScreen.Content() }
    }
}
