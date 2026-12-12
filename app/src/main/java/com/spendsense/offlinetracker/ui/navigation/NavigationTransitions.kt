package com.spendsense.offlinetracker.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavBackStackEntry

enum class AppDestination(
    val route: String,
    val label: String,
    val title: String,
    val icon: ImageVector,
    val orderIndex: Int,
    val showInBottomBar: Boolean
) {
    DASHBOARD("dashboard", "Reports", "SpendSense Offline", Icons.Rounded.Analytics, 0, true),
    SENDERS("senders", "Senders", "Tracked Senders", Icons.Rounded.Sms, 1, true),
    ACTIVITY("activity", "Activity", "Daily Activity Log", Icons.Rounded.History, 2, true),
    AI_ENGINE("ai_engine", "AI Model", "On-Device AI Engine", Icons.Rounded.Memory, 3, true),
    SETTINGS("settings", "Settings", "Settings & Parser Test", Icons.Rounded.Settings, 4, true),
    TAGS("settings/tags", "Tags", "Manage Tags", Icons.AutoMirrored.Rounded.Label, 5, false);

    companion object {
        val bottomBarDestinations: List<AppDestination> = entries.filter { it.showInBottomBar }

        fun fromRoute(route: String?): AppDestination =
            entries.firstOrNull { it.route == route } ?: DASHBOARD
    }
}

object NavigationTransitions {
    private val EmphasizedEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    private const val DURATION_MS = 300
    private const val FADE_DURATION_MS = 220

    fun routeOrder(route: String?): Int = AppDestination.fromRoute(route).orderIndex

    fun isForward(fromRoute: String?, toRoute: String?): Boolean =
        routeOrder(toRoute) >= routeOrder(fromRoute)

    fun enterTransition(
        scope: AnimatedContentTransitionScope<NavBackStackEntry>
    ): EnterTransition {
        val from = scope.initialState.destination.route
        val to = scope.targetState.destination.route
        val forward = isForward(from, to)
        val slideOffset = if (to == AppDestination.TAGS.route) 3 else 5

        return scope.slideIntoContainer(
            towards = if (forward) {
                AnimatedContentTransitionScope.SlideDirection.Start
            } else {
                AnimatedContentTransitionScope.SlideDirection.End
            },
            animationSpec = tween(durationMillis = DURATION_MS, easing = EmphasizedEasing),
            initialOffset = { fullWidth -> fullWidth / slideOffset }
        ) + fadeIn(
            animationSpec = tween(durationMillis = DURATION_MS)
        ) + scaleIn(
            initialScale = 0.97f,
            animationSpec = tween(durationMillis = DURATION_MS, easing = EmphasizedEasing)
        )
    }

    fun exitTransition(
        scope: AnimatedContentTransitionScope<NavBackStackEntry>
    ): ExitTransition {
        val from = scope.initialState.destination.route
        val to = scope.targetState.destination.route
        val forward = isForward(from, to)

        return scope.slideOutOfContainer(
            towards = if (forward) {
                AnimatedContentTransitionScope.SlideDirection.Start
            } else {
                AnimatedContentTransitionScope.SlideDirection.End
            },
            animationSpec = tween(durationMillis = DURATION_MS, easing = EmphasizedEasing),
            targetOffset = { fullWidth -> fullWidth / 6 }
        ) + fadeOut(
            animationSpec = tween(durationMillis = FADE_DURATION_MS)
        ) + scaleOut(
            targetScale = 0.98f,
            animationSpec = tween(durationMillis = DURATION_MS, easing = EmphasizedEasing)
        )
    }

    fun popEnterTransition(
        scope: AnimatedContentTransitionScope<NavBackStackEntry>
    ): EnterTransition {
        return scope.slideIntoContainer(
            towards = AnimatedContentTransitionScope.SlideDirection.End,
            animationSpec = tween(durationMillis = DURATION_MS, easing = EmphasizedEasing),
            initialOffset = { fullWidth -> fullWidth / 5 }
        ) + fadeIn(
            animationSpec = tween(durationMillis = DURATION_MS)
        ) + scaleIn(
            initialScale = 0.97f,
            animationSpec = tween(durationMillis = DURATION_MS, easing = EmphasizedEasing)
        )
    }

    fun popExitTransition(
        scope: AnimatedContentTransitionScope<NavBackStackEntry>
    ): ExitTransition {
        val from = scope.initialState.destination.route
        val slideOffset = if (from == AppDestination.TAGS.route) 2 else 4

        return scope.slideOutOfContainer(
            towards = AnimatedContentTransitionScope.SlideDirection.End,
            animationSpec = tween(durationMillis = DURATION_MS, easing = EmphasizedEasing),
            targetOffset = { fullWidth -> fullWidth / slideOffset }
        ) + fadeOut(
            animationSpec = tween(durationMillis = FADE_DURATION_MS)
        ) + scaleOut(
            targetScale = 0.96f,
            animationSpec = tween(durationMillis = DURATION_MS, easing = EmphasizedEasing)
        )
    }
}
