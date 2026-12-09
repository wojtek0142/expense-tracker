package com.example.expense_tracker.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.expense_tracker.ui.auth.LoginScreen
import com.example.expense_tracker.ui.auth.LoginViewModel
import com.example.expense_tracker.ui.category.CategoryManagementScreen
import com.example.expense_tracker.ui.category.CategoryManagementViewModel
import com.example.expense_tracker.ui.expense.AddExpenseScreen
import com.example.expense_tracker.ui.expense.AddExpenseViewModel
import com.example.expense_tracker.ui.expense.EditExpenseScreen
import com.example.expense_tracker.ui.expense.EditExpenseViewModel
import com.example.expense_tracker.ui.history.HistoryScreen
import com.example.expense_tracker.ui.history.HistoryViewModel
import com.example.expense_tracker.ui.main.MainScreen
import com.example.expense_tracker.ui.main.MainViewModel
import com.example.expense_tracker.ui.receipt.AddReceiptScreen
import com.example.expense_tracker.ui.receipt.ReceiptReviewScreen
import com.example.expense_tracker.ui.receipt.ReceiptReviewViewModel
import com.example.expense_tracker.ui.recurring.RecurringPaymentsScreen
import com.example.expense_tracker.ui.recurring.RecurringPaymentsViewModel
import com.example.expense_tracker.ui.reports.AllCategoriesScreen
import com.example.expense_tracker.ui.reports.CategoryExpensesScreen
import com.example.expense_tracker.ui.reports.CategoryExpensesViewModel
import com.example.expense_tracker.ui.reports.ReportsScreen
import com.example.expense_tracker.ui.reports.ReportsViewModel
import com.example.expense_tracker.ui.settings.SettingsScreen

// Definicja tras nawigacji
sealed class Destination(
    val route: String,
    val title: String,
    val icon: ImageVector
) {
    object Main : Destination("main", "Główny", Icons.Default.Home)
    object AddReceipt : Destination("add_receipt", "Skaner", Icons.Default.AddAPhoto)
    object AddExpense : Destination("add_expense", "Wydatek", Icons.Default.Add)
    object Reports : Destination("reports", "Raporty", Icons.Default.BarChart)
    object Settings : Destination("settings", "Ustawienia", Icons.Default.Settings)

}

@Composable
fun AppNavigation() {
    val navController = rememberNavController()

    val bottomBarItems = listOf(
        Destination.Main,
        Destination.AddReceipt,
        Destination.AddExpense,
        Destination.Reports,
        Destination.Settings
    )

    Scaffold(
        bottomBar = {
            BottomNavigationBar(
                navController = navController,
                items = bottomBarItems
            )
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Destination.Main.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Destination.Main.route) {
                val mainViewModel: MainViewModel = hiltViewModel()
                MainScreen(
                    viewModel = mainViewModel,
                    contentPadding = innerPadding,
                    onExpenseClick = { expenseId ->
                        navController.navigate("edit_expense/$expenseId")
                    },
                    onSeeAllExpensesClick = {
                        navController.navigate("history")
                    },
                    onManageRecurringClick = {
                        navController.navigate("recurring_payments")
                    }
                )
            }
            composable("history") {
                val historyViewModel: HistoryViewModel = hiltViewModel()
                HistoryScreen(
                    viewModel = historyViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onExpenseClick = { expenseId ->
                        navController.navigate("edit_expense/$expenseId")
                    }
                )
            }
            composable(Destination.AddReceipt.route) {
                AddReceiptScreen(
                    onReceiptRecognized = {
                        navController.navigate("receipt_review")
                    }
                )
            }
            composable("receipt_review") {
                val receiptReviewViewModel: ReceiptReviewViewModel = hiltViewModel()
                ReceiptReviewScreen(
                    viewModel = receiptReviewViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onSaved = {
                        // Po zapisie: ekran główny, skaner i weryfikacja zdjęte ze stosu
                        navController.navigate(Destination.Main.route) {
                            popUpTo(navController.graph.findStartDestination().id)
                            launchSingleTop = true
                        }
                    }
                )
            }
            composable(Destination.AddExpense.route) {
                val addExpenseViewModel: AddExpenseViewModel = hiltViewModel()
                AddExpenseScreen(
                    viewModel = addExpenseViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }
            composable("edit_expense/{expenseId}") {
                val editExpenseViewModel: EditExpenseViewModel = hiltViewModel()
                EditExpenseScreen(
                    viewModel = editExpenseViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }
            composable("categories_management") {
                val categoryViewModel: CategoryManagementViewModel = hiltViewModel()
                CategoryManagementScreen(
                    viewModel = categoryViewModel,
                    onNavigateBack = {
                        navController.popBackStack()
                    }
                )
            }
            composable("recurring_payments") {
                val recurringViewModel: RecurringPaymentsViewModel = hiltViewModel()
                RecurringPaymentsScreen(
                    viewModel = recurringViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }
            composable(Destination.Reports.route) {
                val reportsViewModel: ReportsViewModel = hiltViewModel()
                ReportsScreen(
                    viewModel = reportsViewModel,
                    onSeeAllCategoriesClick = {
                        navController.navigate("all_categories")
                    },
                    onCategoryClick = { categoryName ->
                        navController.navigate("category_expenses/$categoryName")
                    }
                )
            }
            composable("all_categories") {
                val reportsViewModel: ReportsViewModel = hiltViewModel()
                AllCategoriesScreen(
                    viewModel = reportsViewModel,
                    onBackClick = {
                        navController.popBackStack()
                    },
                    onCategoryClick = { categoryName ->
                        navController.navigate("category_expenses/$categoryName")
                    }
                )
            }
            composable("category_expenses/{categoryName}") {
                val categoryExpensesViewModel: CategoryExpensesViewModel = hiltViewModel()
                CategoryExpensesScreen(
                    viewModel = categoryExpensesViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onExpenseClick = { expenseId ->
                        navController.navigate("edit_expense/$expenseId")
                    }
                )
            }
            composable(Destination.Settings.route) {
                SettingsScreen(
                    onManageCategoriesClick = {
                        navController.navigate("categories_management")
                    },
                    onLoginClick = {
                        navController.navigate("login")
                    }
                )
            }
            composable("login") {
                val loginViewModel: LoginViewModel = hiltViewModel()
                LoginScreen(
                    viewModel = loginViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onLoggedIn = { navController.popBackStack() }
                )
            }
        }
    }
}