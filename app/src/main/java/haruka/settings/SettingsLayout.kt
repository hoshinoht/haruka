package haruka.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.presentation.more.settings.PreferenceItem
import eu.kanade.presentation.more.settings.widget.PreferenceGroupHeader
import mihon.presentation.core.util.isTabletUi
import tachiyomi.presentation.core.components.material.Scaffold

/** Phone settings have a pinned bar, so their body can compose without waiting for a scaffold measurement. */
@Composable
internal fun SettingsScaffold(
    topBarScrollBehavior: TopAppBarScrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState()),
    topBar: @Composable (TopAppBarScrollBehavior) -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.background,
    content: @Composable (PaddingValues) -> Unit,
) {
    if (isTabletUi()) {
        Scaffold(
            topBarScrollBehavior = topBarScrollBehavior,
            topBar = topBar,
            containerColor = containerColor,
            content = content,
        )
        return
    }

    val padding = ScaffoldDefaults.contentWindowInsets
        .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
        .asPaddingValues()
    Surface(
        modifier = Modifier.fillMaxSize().nestedScroll(topBarScrollBehavior.nestedScrollConnection),
        color = containerColor,
    ) {
        Column {
            topBar(topBarScrollBehavior)
            content(padding)
        }
    }
}

@Composable
internal fun SettingsList(contentPadding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(contentPadding), content = content)
}

@Composable
internal fun CompactPreferences(items: List<Preference>, contentPadding: PaddingValues) {
    SettingsList(contentPadding) {
        items.forEachIndexed { index, preference ->
            when (preference) {
                is Preference.PreferenceGroup -> if (preference.visible) {
                    PreferenceGroupHeader(preference.title)
                    preference.preferenceItems.forEach { PreferenceItem(item = it, highlightKey = null) }
                    if (index < items.lastIndex) Spacer(Modifier.height(12.dp))
                }
                is Preference.PreferenceItem<*, *> -> PreferenceItem(item = preference, highlightKey = null)
            }
        }
    }
}
