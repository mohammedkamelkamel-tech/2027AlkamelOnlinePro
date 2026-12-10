package ye.alkamel.cardsender.ui.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Unified Motion System for «الكامل-مبيعات».
 * Fast, refined, executive transitions strictly under 300ms — never distracting.
 */
object AlKamelMotion {
    const val DURATION_INSTANT = 100
    const val DURATION_FAST = 150
    const val DURATION_STANDARD = 220
    const val DURATION_EMPHASIZED = 280

    val EasingStandard = FastOutSlowInEasing

    fun <T> standardTween(durationMillis: Int = DURATION_STANDARD) = tween<T>(
        durationMillis = durationMillis,
        easing = EasingStandard
    )

    fun <T> tactileSpring() = spring<T>(
        dampingRatio = 0.82f,
        stiffness = Spring.StiffnessMedium
    )

    // RTL-aware screen transitions (forward slides in from left/end in RTL, back slides from right/start)
    fun pageEnter(): EnterTransition =
        fadeIn(tween(DURATION_STANDARD, easing = EasingStandard)) +
            slideInHorizontally(tween(DURATION_STANDARD, easing = EasingStandard)) { -it / 8 }

    fun pageExit(): ExitTransition =
        fadeOut(tween(DURATION_FAST, easing = EasingStandard)) +
            slideOutHorizontally(tween(DURATION_FAST, easing = EasingStandard)) { it / 10 }

    fun pagePopEnter(): EnterTransition =
        fadeIn(tween(DURATION_STANDARD, easing = EasingStandard)) +
            slideInHorizontally(tween(DURATION_STANDARD, easing = EasingStandard)) { it / 8 }

    fun pagePopExit(): ExitTransition =
        fadeOut(tween(DURATION_FAST, easing = EasingStandard)) +
            slideOutHorizontally(tween(DURATION_FAST, easing = EasingStandard)) { -it / 10 }

    fun tabEnter(): EnterTransition = fadeIn(tween(80, easing = EasingStandard))
    fun tabExit(): ExitTransition = fadeOut(tween(60, easing = EasingStandard))
}

/** Subtle tactile press feedback (scales smoothly to 0.975 while pressed). */
@Composable
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.975f
): Modifier {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = AlKamelMotion.tactileSpring(),
        label = "press_scale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Smooth element reveal animation (< 250ms). */
@Composable
fun AlKamelAnimatedReveal(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(AlKamelMotion.DURATION_STANDARD)) +
            slideInVertically(tween(AlKamelMotion.DURATION_STANDARD)) { it / 6 },
        exit = fadeOut(tween(AlKamelMotion.DURATION_FAST)) +
            slideOutVertically(tween(AlKamelMotion.DURATION_FAST)) { it / 8 }
    ) {
        content()
    }
}
