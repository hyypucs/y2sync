package com.hyypucs.y2sync.ui.navigation

import androidx.compose.runtime.Composable
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.hyypucs.y2sync.ui.jobdetail.JobDetailScreen
import com.hyypucs.y2sync.ui.jobdetail.JobDetailViewModel
import com.hyypucs.y2sync.ui.jobedit.JobEditScreen
import com.hyypucs.y2sync.ui.jobedit.JobEditViewModel
import com.hyypucs.y2sync.ui.joblist.JobListScreen
import com.hyypucs.y2sync.ui.joblist.JobListViewModel
import com.hyypucs.y2sync.ui.log.LogScreen
import com.hyypucs.y2sync.ui.log.LogViewModel

@Composable
fun AppNavHost(navController: NavHostController) {
    NavHost(
        navController = navController,
        startDestination = Screen.JobList.route
    ) {
        composable(Screen.JobList.route) {
            val viewModel: JobListViewModel = hiltViewModel()
            JobListScreen(
                viewModel = viewModel,
                onNavigateToAddJob = { navController.navigate(Screen.JobAdd.route) },
                onNavigateToDetailJob = { jobId -> navController.navigate(Screen.JobDetail.createRoute(jobId)) },
                onNavigateToEditJob = { jobId -> navController.navigate(Screen.JobEdit.createRoute(jobId)) },
                onNavigateToLogs = { navController.navigate(Screen.LogList.route) }
            )
        }

        composable(Screen.JobAdd.route) {
            val viewModel: JobEditViewModel = hiltViewModel()
            JobEditScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.JobEdit.route,
            arguments = listOf(navArgument("jobId") { type = NavType.LongType })
        ) {
            val viewModel: JobEditViewModel = hiltViewModel()
            JobEditScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.JobDetail.route,
            arguments = listOf(navArgument("jobId") { type = NavType.LongType })
        ) {
            val viewModel: JobDetailViewModel = hiltViewModel()
            JobDetailScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() },
                onNavigateToEdit = { jobId -> navController.navigate(Screen.JobEdit.createRoute(jobId)) }
            )
        }

        composable(Screen.LogList.route) {
            val viewModel: LogViewModel = hiltViewModel()
            LogScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
