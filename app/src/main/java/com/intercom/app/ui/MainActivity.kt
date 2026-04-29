package com.intercom.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.intercom.app.model.UiEvent
import com.intercom.app.ui.theme.*
import com.intercom.app.viewmodel.GroupViewModel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

// ── Route constants ───────────────────────────────────────────────────────────
object Routes {
    const val SPLASH = "splash"
    const val LOGIN  = "login"
    const val MEMBER_MANAGEMENT = "member_management"
    const val GROUP  = "group"
}

class MainActivity : ComponentActivity() {

    private val viewModel: GroupViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IntercomTheme {
                val navController = rememberNavController()

                // Global UiEvent handler — listens for navigation events from ViewModel
                LaunchedEffect(Unit) {
                    viewModel.uiEvents.collect { event ->
                        when (event) {
                            is UiEvent.NavigateToMemberManagement -> {
                                navController.navigate(Routes.MEMBER_MANAGEMENT) {
                                    popUpTo(Routes.LOGIN) { inclusive = true }
                                }
                            }
                            is UiEvent.NavigateToGroup -> {
                                navController.navigate(Routes.GROUP) {
                                    popUpTo(Routes.MEMBER_MANAGEMENT) { inclusive = true }
                                }
                            }
                            is UiEvent.NavigateBack -> {
                                // Go back to LOGIN, clear other routes from stack
                                navController.navigate(Routes.LOGIN) {
                                    popUpTo(Routes.GROUP) { inclusive = true }
                                }
                            }
                            else -> {}
                        }
                    }
                }

                IntercomNavGraph(
                    navController = navController,
                    viewModel = viewModel
                )
            }
        }
    }
}

// ── Nav Graph ─────────────────────────────────────────────────────────────────

@Composable
fun IntercomNavGraph(
    navController: NavHostController,
    viewModel: GroupViewModel
) {
    NavHost(
        navController = navController,
        startDestination = Routes.SPLASH,
        enterTransition = {
            fadeIn(animationSpec = tween(300)) +
                    slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left, tween(300))
        },
        exitTransition = {
            fadeOut(animationSpec = tween(300)) +
                    slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Left, tween(300))
        },
        popEnterTransition = {
            fadeIn(animationSpec = tween(300)) +
                    slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Right, tween(300))
        },
        popExitTransition = {
            fadeOut(animationSpec = tween(300)) +
                    slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Right, tween(300))
        }
    ) {

        // ── Splash ────────────────────────────────────────────────────────
        composable(Routes.SPLASH) {
            SplashScreen(
                onSplashComplete = {
                    navController.navigate(Routes.LOGIN) {
                        // Remove splash from back stack — user can't go back to it
                        popUpTo(Routes.SPLASH) { inclusive = true }
                    }
                }
            )
        }

        // ── Login ─────────────────────────────────────────────────────────
        composable(Routes.LOGIN) {
            LoginScreen(
                viewModel = viewModel
            )
        }

        // ── Member Management ─────────────────────────────────────────────
        composable(Routes.MEMBER_MANAGEMENT) {
            MemberManagementScreen(
                viewModel = viewModel
            )
        }

        // ── Group (Intercom Room) ─────────────────────────────────────────
        composable(Routes.GROUP) {
            GroupScreen(
                viewModel = viewModel,
                onNavigateBack = {
                    navController.navigate(Routes.LOGIN) {
                        popUpTo(Routes.GROUP) { inclusive = true }
                    }
                }
            )
        }
    }
}

// ── Splash Screen ─────────────────────────────────────────────────────────────

@Composable
fun SplashScreen(onSplashComplete: () -> Unit) {

    // Animate logo scale in
    val scale = remember { Animatable(0.6f) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        // coroutineScope lets us launch parallel child coroutines inside LaunchedEffect
        coroutineScope {
            launch { scale.animateTo(1f, animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy)) }
            launch { alpha.animateTo(1f, animationSpec = tween(600)) }
        }
        // Hold for 1.8s then navigate
        delay(1800)
        onSplashComplete()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Navy),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .scale(scale.value)
                .then(Modifier) // alpha applied via graphicsLayer below
        ) {
            // Logo box
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(NavyVariant),
                contentAlignment = Alignment.Center
            ) {
                Text(text = "📡", fontSize = 44.sp)
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "INTERCOM",
                fontSize = 30.sp,
                color = TextPrimary,
                letterSpacing = 6.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Voice. Instant. Together.",
                fontSize = 14.sp,
                color = Accent,
                letterSpacing = 1.sp
            )
        }
    }
}