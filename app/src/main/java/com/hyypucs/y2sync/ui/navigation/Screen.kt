package com.hyypucs.y2sync.ui.navigation

sealed class Screen(val route: String) {
    object JobList : Screen("job_list")
    object JobAdd : Screen("job_add")
    object JobEdit : Screen("job_edit/{jobId}") {
        fun createRoute(jobId: Long) = "job_edit/$jobId"
    }
    object JobDetail : Screen("job_detail/{jobId}") {
        fun createRoute(jobId: Long) = "job_detail/$jobId"
    }
    object LogList : Screen("log_list")
}
