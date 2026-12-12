@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package haruka.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntOffset
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.NavMetadataKey
import androidx.navigation3.runtime.contains
import androidx.navigation3.runtime.metadata
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import eu.kanade.presentation.more.settings.screen.SettingsMainScreen
import eu.kanade.presentation.more.settings.screen.SettingsSecurityScreen
import haruka.motion.AnimationProfile
import haruka.motion.LocalAnimationProfile
import haruka.motion.sharedAxisXTransition
import kotlinx.coroutines.flow.first
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.TwoPaneSettingsScene
import mihon.presentation.core.util.isTabletUi
import soup.compose.material.motion.animation.materialSharedAxisX
import soup.compose.material.motion.animation.rememberSlideDistance

private object SettingsOverlayKey : NavMetadataKey<Boolean>

internal fun settingsOverlayMetadata() = metadata { put(SettingsOverlayKey, true) }

@Composable
internal fun rememberSettingsOverlayStrategy(): SceneStrategy<NavKey> {
    val enabled = settingsOverlayEnabled()
    return remember(enabled) { SettingsOverlayStrategy(enabled) }
}

@Composable
private fun settingsOverlayEnabled(): Boolean =
    !isTabletUi() && LocalAnimationProfile.current == AnimationProfile.EXPRESSIVE

/** Keep the Settings list mounted and animate its layer with the same forward and back springs. */
@Composable
internal fun SettingsUnderlay(content: @Composable () -> Unit) {
    if (!settingsOverlayEnabled()) {
        content()
        return
    }

    val navigator = LocalNavigator.current
    val covered = navigator.current == SettingsSecurityScreen && navigator.previous == SettingsMainScreen
    val distance = rememberSlideDistance()
    val motion = MaterialTheme.motionScheme
    val transition = updateTransition(covered, label = "Settings underlay")
    val offset by transition.animateIntOffset(transitionSpec = { motion.defaultSpatialSpec() }) {
        if (it) IntOffset(-distance, 0) else IntOffset.Zero
    }
    val opacity by transition.animateFloat(
        transitionSpec = { if (targetState) motion.fastEffectsSpec() else motion.defaultEffectsSpec() },
    ) { if (it) 0f else 1f }

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                translationX = offset.x.toFloat()
                alpha = opacity
            }
            .blockPointerInput(covered),
    ) {
        content()
    }
}

private class SettingsOverlayStrategy(private val enabled: Boolean) : SceneStrategy<NavKey> {
    override fun SceneStrategyScope<NavKey>.calculateScene(entries: List<NavEntry<NavKey>>): Scene<NavKey>? {
        if (!enabled || entries.size < 2) return null
        val detail = entries.last()
        if (!detail.metadata.contains(SettingsOverlayKey)) return null
        if (!entries[entries.lastIndex - 1].metadata.contains(TwoPaneSettingsScene.ListKey)) return null
        return SettingsOverlayScene(detail, entries.dropLast(1))
    }
}

private data class SettingsOverlayScene(
    val detail: NavEntry<NavKey>,
    override val previousEntries: List<NavEntry<NavKey>>,
) : OverlayScene<NavKey> {
    override val key = detail.contentKey
    override val entries = listOf(detail)
    override val overlaidEntries = previousEntries

    private val visibility = MutableTransitionState(false).apply { targetState = true }
    private var removing by mutableStateOf(false)

    override val content: @Composable () -> Unit = {
        val navigator = LocalNavigator.current
        BackHandler(enabled = !removing) { navigator.pop() }
        val distance = rememberSlideDistance()
        val enter = sharedAxisXTransition<Boolean>(distance, { true }) { forward ->
            materialSharedAxisX(forward = forward, slideDistance = distance)
        }
        val exit = sharedAxisXTransition<Boolean>(distance, { false }) { forward ->
            materialSharedAxisX(forward = forward, slideDistance = distance)
        }
        val transition = rememberTransition(visibility, label = "Settings detail")
        transition.AnimatedContent(
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val spec = if (targetState) enter() else exit()
                ContentTransform(spec.targetContentEnter, spec.initialContentExit, sizeTransform = null)
            },
        ) { visible ->
            Box(Modifier.fillMaxSize().blockPointerInput(removing)) {
                if (visible) detail.Content()
            }
        }
    }

    override suspend fun onRemove() {
        removing = true
        visibility.targetState = false
        snapshotFlow { visibility.isIdle && !visibility.currentState }.first { it }
    }
}

private fun Modifier.blockPointerInput(blocked: Boolean): Modifier = pointerInput(blocked) {
    if (!blocked) return@pointerInput
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}
