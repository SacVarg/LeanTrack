package com.sacvarg.leantrack.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.sacvarg.leantrack.core.model.MealType
import com.sacvarg.leantrack.ui.AppViewModel
import com.sacvarg.leantrack.ui.MainTab
import com.sacvarg.leantrack.ui.screens.DiaryScreen
import com.sacvarg.leantrack.ui.screens.FoodCalorieCalculatorScreen
import com.sacvarg.leantrack.ui.screens.HomeScreen
import com.sacvarg.leantrack.ui.screens.OnboardingScreen
import com.sacvarg.leantrack.ui.screens.PlanScreen
import com.sacvarg.leantrack.ui.screens.ProfileScreen
import com.sacvarg.leantrack.ui.screens.ProgressScreen
import com.sacvarg.leantrack.ui.screens.ScannerScreen
import com.sacvarg.leantrack.ui.screens.SearchScreen
import com.sacvarg.leantrack.ui.screens.CustomFoodScreen
import java.time.LocalDate

object Routes {
    const val MAIN = "main"
    const val SEARCH = "search/{date}/{meal}"
    const val CUSTOM_FOOD = "customFood"
    const val SCANNER = "scanner"
    const val CALCULATOR = "calculator"
    const val CALCULATOR_SCAN = "calculator/scan"

    fun search(date: LocalDate, meal: MealType): String = "search/${date.toEpochDay()}/${meal.key}"
    fun searchToday(meal: MealType): String = search(LocalDate.now(), meal)
}

@Composable
fun LeanTrackRoot(vm: AppViewModel) {
    val onboarding by vm.onboardingComplete.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshToday() }
    when (onboarding) {
        null -> SplashScreen()
        false -> OnboardingScreen(vm)
        true -> MainNavHost(vm)
    }
}

@Composable
private fun SplashScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(84.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Flag,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp),
                )
            }
            Text("LeanTrack", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(6.dp))
            Text("Eat smarter, lose fat steadily", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(22.dp))
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
        }
    }
}

@Composable
private fun MainNavHost(vm: AppViewModel) {
    val navController = rememberNavController()
    val today = LocalDate.now()

    NavHost(navController = navController, startDestination = Routes.MAIN) {
        composable(Routes.MAIN) {
            MainScreen(
                vm = vm,
                onAddFood = { date, meal -> navController.navigate(Routes.search(date, meal)) },
                onOpenSearch = { date, meal -> navController.navigate(Routes.search(date, meal)) },
                onOpenScanner = { navController.navigate(Routes.SCANNER) },
                onOpenCalculator = { navController.navigate(Routes.CALCULATOR) { launchSingleTop = true } },
            )
        }
        composable(
            route = Routes.SEARCH,
            arguments = listOf(
                navArgument("date") { type = NavType.LongType },
                navArgument("meal") { type = NavType.StringType },
            ),
        ) { entry ->
            val dateEpochDay = entry.arguments?.getLong("date") ?: today.toEpochDay()
            val mealKey = entry.arguments?.getString("meal")
            val meal = MealType.fromKey(mealKey)
            SearchScreen(
                vm = vm,
                dateEpochDay = dateEpochDay,
                initialMeal = meal,
                onBack = { navController.popBackStack() },
                onAdded = {
                    vm.selectTab(MainTab.DIARY)
                    navController.popBackStack(Routes.MAIN, inclusive = false)
                },
                onCreateCustom = {
                    navController.navigate(Routes.CUSTOM_FOOD) { launchSingleTop = true }
                },
                onOpenScanner = {
                    navController.navigate(Routes.SCANNER) { launchSingleTop = true }
                },
                onOpenCalculator = {
                    navController.navigate(Routes.CALCULATOR) { launchSingleTop = true }
                },
            )
        }
        composable(Routes.CUSTOM_FOOD) {
            CustomFoodScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onLogged = {
                    vm.selectTab(MainTab.DIARY)
                    navController.popBackStack(Routes.MAIN, inclusive = false)
                },
            )
        }
        composable(Routes.SCANNER) {
            ScannerScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onOpenCustom = {
                    navController.navigate(Routes.CUSTOM_FOOD) { launchSingleTop = true }
                },
                onLogged = {
                    vm.selectTab(MainTab.DIARY)
                    navController.popBackStack(Routes.MAIN, inclusive = false)
                },
            )
        }
        composable(Routes.CALCULATOR) {
            FoodCalorieCalculatorScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onOpenScan = { navController.navigate(Routes.CALCULATOR_SCAN) { launchSingleTop = true } },
                onOpenDiary = {
                    vm.selectTab(MainTab.DIARY)
                    navController.popBackStack(Routes.MAIN, inclusive = false)
                },
            )
        }
        composable(Routes.CALCULATOR_SCAN) {
            ScannerScreen(
                vm = vm,
                calculatorMode = true,
                onBack = { navController.popBackStack() },
                onOpenCustom = {
                    vm.container.scanSession.calculatorManual = true
                    navController.popBackStack()
                },
                onLogged = {},
                onCalculatorDone = { navController.popBackStack() },
            )
        }
    }
}

@Composable
private fun MainScreen(
    vm: AppViewModel,
    onAddFood: (LocalDate, MealType) -> Unit,
    onOpenSearch: (LocalDate, MealType) -> Unit,
    onOpenScanner: () -> Unit,
    onOpenCalculator: () -> Unit,
) {
    val tab by vm.selectedTab.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    var diaryDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                MainTab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { vm.selectTab(item) },
                        icon = { Icon(tabIcon(item), contentDescription = item.label) },
                        label = { Text(item.label, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab == MainTab.DIARY || tab == MainTab.HOME) {
                ExtendedFloatingActionButton(
                    onClick = {
                        val meal = MealType.suggestedForHour(java.time.LocalTime.now().hour)
                        onAddFood(if (tab == MainTab.DIARY) LocalDate.ofEpochDay(diaryDay) else today, meal)
                    },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Add food") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (tab) {
                MainTab.HOME -> HomeScreen(
                    vm = vm,
                    onAddFood = { meal -> onAddFood(today, meal) },
                    onOpenSearch = { onOpenSearch(today, MealType.suggestedForHour(java.time.LocalTime.now().hour)) },
                    onOpenScanner = onOpenScanner,
                    onOpenCalculator = onOpenCalculator,
                )
                MainTab.DIARY -> DiaryScreen(
                    vm = vm,
                    date = LocalDate.ofEpochDay(diaryDay),
                    onDateChange = { diaryDay = it.toEpochDay() },
                    onAddFood = { date, meal -> onAddFood(date, meal) },
                )
                MainTab.PROGRESS -> ProgressScreen(vm)
                MainTab.PLAN -> PlanScreen(vm)
                MainTab.PROFILE -> ProfileScreen(vm)
            }
        }
    }
}

private fun tabIcon(tab: MainTab): ImageVector = when (tab) {
    MainTab.HOME -> Icons.Outlined.Home
    MainTab.DIARY -> Icons.Outlined.CalendarMonth
    MainTab.PROGRESS -> Icons.Outlined.BarChart
    MainTab.PLAN -> Icons.Outlined.Flag
    MainTab.PROFILE -> Icons.Outlined.Person
}
