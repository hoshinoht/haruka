package eu.kanade.presentation.more.settings

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.components.AppBar
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun PreferenceScaffold(
    titleRes: StringResource,
    actions: @Composable RowScope.() -> Unit = {},
    onBackPressed: (() -> Unit)? = null,
    // FORK(fix) -->
    compact: Boolean = false,
    // FORK <--
    itemsProvider: @Composable () -> List<Preference>,
) {
    // FORK(fix) -->
    haruka.settings.SettingsScaffold(
        // FORK <--
        topBar = {
            AppBar(
                title = stringResource(titleRes),
                navigateUp = onBackPressed,
                actions = actions,
                scrollBehavior = it,
            )
        },
        content = { contentPadding ->
            // FORK(fix) --> Short phone pages can compose all rows without a lazy measurement pass.
            val items = itemsProvider()
            val openedWithoutHighlight = androidx.compose.runtime.remember {
                eu.kanade.presentation.more.settings.screen.SearchableSettings.highlightKey == null
            }
            if (compact && !mihon.presentation.core.util.isTabletUi() && openedWithoutHighlight) {
                haruka.settings.CompactPreferences(items, contentPadding)
                return@SettingsScaffold
            }
            // FORK <--
            PreferenceScreen(
                // FORK(fix) -->
                items = items,
                // FORK <--
                contentPadding = contentPadding,
            )
        },
    )
}
