package com.devson.vedinsta.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController

/**
 * Standardized Material 3 Expressive navigation transition specs and double-tap navigation guard.
 */
object NavTransitions {

    val ExpressiveEmphasizedEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

    // Shared Axis X (Forward / Back for Settings & Detail screens)
    val sharedAxisXEnter: EnterTransition =
        slideInHorizontally(
            animationSpec = tween(durationMillis = 260, easing = ExpressiveEmphasizedEasing),
            initialOffsetX = { (it * 0.18f).toInt() }
        ) + fadeIn(animationSpec = tween(durationMillis = 260, easing = ExpressiveEmphasizedEasing))

    val sharedAxisXExit: ExitTransition =
        slideOutHorizontally(
            animationSpec = tween(durationMillis = 200, easing = ExpressiveEmphasizedEasing),
            targetOffsetX = { -(it * 0.08f).toInt() }
        ) + fadeOut(animationSpec = tween(durationMillis = 200, easing = ExpressiveEmphasizedEasing))

    val sharedAxisXPopEnter: EnterTransition =
        slideInHorizontally(
            animationSpec = tween(durationMillis = 240, easing = ExpressiveEmphasizedEasing),
            initialOffsetX = { -(it * 0.08f).toInt() }
        ) + fadeIn(animationSpec = tween(durationMillis = 240, easing = ExpressiveEmphasizedEasing))

    val sharedAxisXPopExit: ExitTransition =
        slideOutHorizontally(
            animationSpec = tween(durationMillis = 220, easing = ExpressiveEmphasizedEasing),
            targetOffsetX = { (it * 0.18f).toInt() }
        ) + fadeOut(animationSpec = tween(durationMillis = 220, easing = ExpressiveEmphasizedEasing))

    // Media Viewer / Fullscreen Modal (PostViewScreen, WhatsAppStatusViewScreen, MediaSelectionCarouselScreen)
    val mediaViewerEnter: EnterTransition =
        scaleIn(
            initialScale = 0.94f,
            animationSpec = tween(durationMillis = 260, easing = ExpressiveEmphasizedEasing)
        ) + fadeIn(animationSpec = tween(durationMillis = 260, easing = ExpressiveEmphasizedEasing))

    val mediaViewerExit: ExitTransition =
        fadeOut(animationSpec = tween(durationMillis = 180, easing = ExpressiveEmphasizedEasing))

    val mediaViewerPopEnter: EnterTransition =
        fadeIn(animationSpec = tween(durationMillis = 200, easing = ExpressiveEmphasizedEasing))

    val mediaViewerPopExit: ExitTransition =
        scaleOut(
            targetScale = 0.94f,
            animationSpec = tween(durationMillis = 200, easing = ExpressiveEmphasizedEasing)
        ) + fadeOut(animationSpec = tween(durationMillis = 200, easing = ExpressiveEmphasizedEasing))

    // Fade Through (Top-level switches / Auth screens)
    val fadeThroughEnter: EnterTransition =
        scaleIn(
            initialScale = 0.96f,
            animationSpec = tween(durationMillis = 240, easing = ExpressiveEmphasizedEasing)
        ) + fadeIn(animationSpec = tween(durationMillis = 240, easing = ExpressiveEmphasizedEasing))

    val fadeThroughExit: ExitTransition =
        fadeOut(animationSpec = tween(durationMillis = 180, easing = ExpressiveEmphasizedEasing))

    val fadeThroughPopEnter: EnterTransition =
        scaleIn(
            initialScale = 0.96f,
            animationSpec = tween(durationMillis = 220, easing = ExpressiveEmphasizedEasing)
        ) + fadeIn(animationSpec = tween(durationMillis = 220, easing = ExpressiveEmphasizedEasing))

    val fadeThroughPopExit: ExitTransition =
        fadeOut(animationSpec = tween(durationMillis = 180, easing = ExpressiveEmphasizedEasing))
}

/**
 * Guards navigation against rapid double-taps that would push duplicate destinations onto the back stack.
 */
fun NavHostController.navigateSafely(route: String) {
    if (currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) {
        navigate(route) {
            launchSingleTop = true
        }
    }
}
