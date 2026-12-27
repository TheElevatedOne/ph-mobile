package red.elevated.phmobile.ui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.unit.IntOffset

/**
 * One set of motion values for the whole app (Material 3 "emphasized" easing), so nothing snaps or flies past:
 * small changes 180 ms, page changes 300 ms, sheets / the video page 350 ms.
 */
object Motion {
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    const val SHORT = 180
    const val MEDIUM = 300
    const val LONG = 350

    fun <T> enter(ms: Int = MEDIUM): FiniteAnimationSpec<T> = tween(ms, easing = EmphasizedDecelerate)
    fun <T> exit(ms: Int = SHORT): FiniteAnimationSpec<T> = tween(ms, easing = EmphasizedAccelerate)

    /** Forward navigation: the new page fades in while moving a little from the right (with [rtl] from the left). */
    fun pageEnter(rtl: Boolean): EnterTransition = fadeIn(enter(MEDIUM)) + slideInHorizontally(tween<IntOffset>(MEDIUM, easing = Emphasized)) { if (rtl) -it / 10 else it / 10 }
    fun pageExit(rtl: Boolean): ExitTransition = fadeOut(tween(MEDIUM / 2, easing = EmphasizedAccelerate)) + slideOutHorizontally(tween<IntOffset>(MEDIUM, easing = Emphasized)) { if (rtl) it / 20 else -it / 20 }
    fun pagePopEnter(rtl: Boolean): EnterTransition = fadeIn(enter(MEDIUM)) + slideInHorizontally(tween<IntOffset>(MEDIUM, easing = Emphasized)) { if (rtl) it / 20 else -it / 20 }
    fun pagePopExit(rtl: Boolean): ExitTransition = fadeOut(tween(MEDIUM / 2, easing = EmphasizedAccelerate)) + slideOutHorizontally(tween<IntOffset>(MEDIUM, easing = Emphasized)) { if (rtl) -it / 10 else it / 10 }

    /** The video page rising from / dropping back to the mini player. */
    val sheetEnter: EnterTransition = slideInVertically(tween<IntOffset>(LONG, easing = EmphasizedDecelerate)) { it } + fadeIn(tween(LONG / 2))
    val sheetExit: ExitTransition = slideOutVertically(tween<IntOffset>(LONG - 50, easing = EmphasizedAccelerate)) { it } + fadeOut(tween(LONG - 50))
}
