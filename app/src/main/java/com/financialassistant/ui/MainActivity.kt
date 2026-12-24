package com.financialassistant.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.compose.rememberNavController
import com.financialassistant.tracking.PurposePromptNotifier
import com.financialassistant.ui.navigation.AppNavigation
import com.financialassistant.ui.navigation.Screen
import com.financialassistant.ui.theme.FinancialAssistantTheme
import com.financialassistant.viewmodel.DetailsViewModel
import com.financialassistant.viewmodel.HomeViewModel
import com.financialassistant.viewmodel.IncomingViewModel
import com.financialassistant.viewmodel.SettingsViewModel
import com.financialassistant.viewmodel.TransactionsViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val homeViewModel: HomeViewModel by viewModels()
    private val transactionsViewModel: TransactionsViewModel by viewModels()
    private val settingsViewModel: SettingsViewModel by viewModels()
    private val incomingViewModel: IncomingViewModel by viewModels()
    private val detailsViewModel: DetailsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pendingReceipt = intent?.receiptForPurposePrompt()

        setContent {
            FinancialAssistantTheme {
                val navController = rememberNavController()

                LaunchedEffect(pendingReceipt) {
                    if (!pendingReceipt.isNullOrBlank()) {
                        navController.navigate(Screen.Details.createRoute(pendingReceipt))
                    }
                }

                AppNavigation(
                    navController = navController,
                    homeViewModel = homeViewModel,
                    transactionsViewModel = transactionsViewModel,
                    settingsViewModel = settingsViewModel,
                    incomingViewModel = incomingViewModel,
                    detailsViewModel = detailsViewModel
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Recreate to handle the navigation simply; the prompt intent is rare.
        val receipt = intent.receiptForPurposePrompt()
        if (!receipt.isNullOrBlank()) {
            recreate()
        }
    }
}

private fun Intent.receiptForPurposePrompt(): String? {
    if (!getBooleanExtra(PurposePromptNotifier.EXTRA_PROMPT_PURPOSE, false)) return null
    return getStringExtra(PurposePromptNotifier.EXTRA_RECEIPT_NUMBER)
}
