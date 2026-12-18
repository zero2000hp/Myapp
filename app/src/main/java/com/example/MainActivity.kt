package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Kitchen
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ai.RenalMealPlanGenerator
import com.example.data.RenalRepository
import com.example.domain.RenalClinicalEngine
import com.example.firebase.authStateFlow
import com.example.firebase.configureAppCheck
import com.example.firebase.signOutGoogle
import com.example.model.PatientProfile
import com.example.model.UiState
import com.example.notifications.ReminderScheduler
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.FridgeScreen
import com.example.ui.screens.HealthProfileScreen
import com.example.ui.screens.RecipeDetailScreen
import com.example.ui.screens.WaterAndRemindersScreen
import com.example.ui.screens.WeeklyPlanScreen
import com.example.ui.theme.RenalDietTheme
import com.example.viewmodel.RenalDietViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

private const val ROUTE_WEEKLY_PLAN = "weekly_plan"
private const val ROUTE_FRIDGE = "fridge"
private const val ROUTE_WATER_REMINDERS = "water_reminders"
private const val ROUTE_HEALTH_PROFILE = "health_profile"
private const val ROUTE_RECIPE_DETAIL = "recipe_detail/{dayIndex}/{mealId}"

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopLevelDestinations = listOf(
    NavDestinationItem(
        route = ROUTE_WEEKLY_PLAN,
        label = "Thực đơn",
        selectedIcon = Icons.Filled.CalendarMonth,
        unselectedIcon = Icons.Outlined.CalendarMonth,
        testTag = "nav_weekly_plan"
    ),
    NavDestinationItem(
        route = ROUTE_FRIDGE,
        label = "Tủ lạnh",
        selectedIcon = Icons.Filled.Kitchen,
        unselectedIcon = Icons.Outlined.Kitchen,
        testTag = "nav_fridge"
    ),
    NavDestinationItem(
        route = ROUTE_WATER_REMINDERS,
        label = "Nhắc nước",
        selectedIcon = Icons.Filled.WaterDrop,
        unselectedIcon = Icons.Outlined.WaterDrop,
        testTag = "nav_water_reminders"
    ),
    NavDestinationItem(
        route = ROUTE_HEALTH_PROFILE,
        label = "Sức khỏe",
        selectedIcon = Icons.Filled.Favorite,
        unselectedIcon = Icons.Outlined.FavoriteBorder,
        testTag = "nav_health_profile"
    )
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent BEFORE any UI or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            RenalDietRoot()
        }
    }
}

@Composable
private fun RenalDietRoot() {
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compactScreen = maxWidth < 380.dp
        val useNavRail = maxWidth >= 700.dp

        if (user == null) {
            RenalDietTheme(extraLargeFont = false, compactScreen = compactScreen) {
                AuthScreen(onAuthSuccess = { })
            }
        } else {
            key(user.uid) {
                AuthenticatedAppShell(
                    currentUserId = user.uid,
                    userEmail = user.email,
                    compactScreen = compactScreen,
                    useNavRail = useNavRail
                )
            }
        }
    }
}

@Composable
private fun AuthenticatedAppShell(
    currentUserId: String,
    userEmail: String?,
    compactScreen: Boolean,
    useNavRail: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: RenalDietViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                RenalDietViewModel(
                    repository = RenalRepository(db),
                    mealPlanGenerator = RenalMealPlanGenerator(),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val fridgeState by viewModel.fridgeState.collectAsStateWithLifecycle()
    val weeklyPlanState by viewModel.weeklyPlanState.collectAsStateWithLifecycle()
    val waterLogState by viewModel.waterLogState.collectAsStateWithLifecycle()
    val remindersState by viewModel.remindersState.collectAsStateWithLifecycle()
    val aiState by viewModel.aiGenerationState.collectAsStateWithLifecycle()
    val feedbackMessage by viewModel.feedbackMessage.collectAsStateWithLifecycle()

    val activeProfile = (profileState as? UiState.Success)?.data
        ?: PatientProfile(userId = currentUserId)
    val evaluation = remember(activeProfile) { RenalClinicalEngine.evaluate(activeProfile) }

    // Keep Android local notification alarms synced with Firestore reminder schedules
    LaunchedEffect(remindersState) {
        val list = (remindersState as? UiState.Success)?.data
        if (!list.isNullOrEmpty()) {
            ReminderScheduler.syncAllReminders(context, list)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(feedbackMessage) {
        val msg = feedbackMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    RenalDietTheme(
        extraLargeFont = activeProfile.extraLargeFont,
        compactScreen = compactScreen
    ) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route
        val isTopLevel = TopLevelDestinations.any { it.route == currentRoute }

        val navigateToTab: (String) -> Unit = { route ->
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (isTopLevel && !useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        TopLevelDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                modifier = Modifier.testTag(dest.testTag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label,
                                        modifier = Modifier.size(if (compactScreen) 24.dp else 26.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = dest.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = if (compactScreen) 11.5.sp else 13.sp,
                                            lineHeight = if (compactScreen) 14.sp else 16.sp
                                        ),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (isTopLevel && useNavRail) {
                        NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                            TopLevelDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateToTab(dest.route) },
                                    modifier = Modifier.testTag(dest.testTag),
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = dest.label,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_WEEKLY_PLAN,
                            modifier = Modifier
                                .widthIn(max = 760.dp)
                                .fillMaxSize()
                        ) {
                            composable(ROUTE_WEEKLY_PLAN) {
                                WeeklyPlanScreen(
                                    profile = activeProfile,
                                    evaluation = evaluation,
                                    weeklyPlanState = weeklyPlanState,
                                    extraLargeFont = activeProfile.extraLargeFont,
                                    onToggleFontSize = {
                                        viewModel.toggleExtraLargeFont(!activeProfile.extraLargeFont)
                                    },
                                    onGoToFridge = { navigateToTab(ROUTE_FRIDGE) },
                                    onOpenMealDetail = { dayIdx, mealId ->
                                        navController.navigate("recipe_detail/$dayIdx/$mealId")
                                    }
                                )
                            }

                            composable(ROUTE_FRIDGE) {
                                FridgeScreen(
                                    profile = activeProfile,
                                    evaluation = evaluation,
                                    fridgeState = fridgeState,
                                    aiState = aiState,
                                    onAddItem = { name, cat, qty ->
                                        viewModel.addFridgeItem(name, cat, qty)
                                    },
                                    onDeleteItem = { itemId ->
                                        viewModel.deleteFridgeItem(itemId)
                                    },
                                    onGenerateWeeklyPlan = {
                                        viewModel.generateWeeklyPlanFromFridge(
                                            onPlanReady = { navigateToTab(ROUTE_WEEKLY_PLAN) }
                                        )
                                    }
                                )
                            }

                            composable(ROUTE_WATER_REMINDERS) {
                                WaterAndRemindersScreen(
                                    profile = activeProfile,
                                    waterLogState = waterLogState,
                                    remindersState = remindersState,
                                    onToggleWaterTick = { slot, allWater ->
                                        viewModel.toggleWaterSlotTick(slot, allWater)
                                    },
                                    onToggleReminderEnabled = { id, enabled ->
                                        viewModel.toggleReminderNotification(id, enabled)
                                    },
                                    onSaveReminder = { rem ->
                                        viewModel.saveReminder(rem)
                                    },
                                    onDeleteReminder = { id ->
                                        viewModel.deleteReminder(id)
                                    },
                                    onShowToast = { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                )
                            }

                            composable(ROUTE_HEALTH_PROFILE) {
                                HealthProfileScreen(
                                    profile = activeProfile,
                                    userEmail = userEmail,
                                    onSaveProfile = { updated ->
                                        viewModel.savePatientProfile(updated)
                                    },
                                    onToggleExtraLargeFont = { enabled ->
                                        viewModel.toggleExtraLargeFont(enabled)
                                    },
                                    onSignOut = {
                                        signOutGoogle(
                                            credentialManager = credentialManager,
                                            scope = scope
                                        )
                                    }
                                )
                            }

                            composable(
                                route = ROUTE_RECIPE_DETAIL,
                                arguments = listOf(
                                    navArgument("dayIndex") { type = NavType.IntType },
                                    navArgument("mealId") { type = NavType.StringType }
                                )
                            ) { entry ->
                                val dayIndex = entry.arguments?.getInt("dayIndex") ?: 0
                                val mealId = entry.arguments?.getString("mealId").orEmpty()
                                val plan = (weeklyPlanState as? UiState.Success)?.data
                                val day = plan?.days?.getOrNull(dayIndex)
                                val meal = day?.meals?.firstOrNull { it.mealId == mealId }

                                if (day != null && meal != null) {
                                    RecipeDetailScreen(
                                        dayIndex = dayIndex,
                                        dayName = day.dayName,
                                        meal = meal,
                                        completedStepKeys = plan.completedStepKeys,
                                        onToggleStep = { stepIdx ->
                                            viewModel.toggleCookingStep(
                                                dayIndex = dayIndex,
                                                mealId = meal.mealId,
                                                stepIndex = stepIdx,
                                                totalStepsInMeal = meal.steps.size
                                            )
                                        },
                                        onBack = { navController.popBackStack() }
                                    )
                                } else {
                                    LaunchedEffect(Unit) {
                                        navController.popBackStack()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

