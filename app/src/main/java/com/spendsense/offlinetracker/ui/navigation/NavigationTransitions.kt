package com.spendsense.offlinetracker.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.IntOffset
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
    // Crisp cubic deceleration curve for modern edge-to-edge horizontal wipe
    private val WipeEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    private const val WIPE_DURATION_MS = 280
    private val SlideSpec = tween<IntOffset>(durationMillis = WIPE_DURATION_MS, easing = WipeEasing)

    fun routeOrder(route: String?): Int = AppDestination.fromRoute(route).orderIndex

    fun isForward(fromRoute: String?, toRoute: String?): Boolean =
        routeOrder(toRoute) >= routeOrder(fromRoute)

    fun enterTransition(
        scope: AnimatedContentTransitionScope<NavBackStackEntry>
    ): EnterTransition {
        val forward = isForward(
            scope.initialState.destination.route,
            scope.targetState.destination.route
        )
        return scope.slideIntoContainer(
            towards = if (forward) {
                AnimatedContentTransitionScope.SlideDirection.Start
            } else {
                AnimatedContentTransitionScope.SlideDirection.End
            },
            animationSpec = SlideSpec,
            initialOffset = { fullWidth -> fullWidth }
        )
    }

    fun exitTransition(
        scope: AnimatedContentTransitionScope<NavBackStackEntry>
    ): ExitTransition {
        val forward = isForward(
            scope.initialState.destination.route,
            scope.targetState.destination.route
        )
        return scope.slideOutOfContainer(
            towards = if (forward) {
                AnimatedContentTransitionScope.SlideDirection.Start
            } else {
                AnimatedContentTransitionScope.SlideDirection.End
            },
            animationSpec = SlideSpec,
            targetOffset = { fullWidth -> fullWidth / 3 }
        )
    }

    fun popEnterTransition(
        scope: AnimatedContentTransitionScope<NavBackStackEntry>
    ): EnterTransition {
        return scope.slideIntoContainer(
            towards = AnimatedContentTransitionScope.SlideDirection.End,
            animationSpec = SlideSpec,
            initialOffset = { fullWidth -> fullWidth / 3 }
        )
    }

    fun popExitTransition(
        scope: AnimatedContentTransitionScope<NavBackStackEntry>
    ): ExitTransition {
        return scope.slideOutOfContainer(
            towards = AnimatedContentTransitionScope.SlideDirection.End,
            animationSpec = SlideSpec,
            targetOffset = { fullWidth -> fullWidth }
        )
    }
}
