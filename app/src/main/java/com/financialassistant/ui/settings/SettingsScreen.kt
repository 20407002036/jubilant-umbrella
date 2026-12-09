package com.financialassistant.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.financialassistant.tracking.MsisdnNormalizer
import com.financialassistant.tracking.TrackedLinePreferences
import com.financialassistant.ui.theme.*
import com.financialassistant.viewmodel.ImportStatus
import com.financialassistant.viewmodel.SettingsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val scrollState = rememberScrollState()

    var showResetDialog by remember { mutableStateOf(false) }

    val hasReadSms = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
    val hasReceiveSms = ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
    val hasPhoneState = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    LaunchedEffect(hasReadSms, hasReceiveSms) {
        viewModel.setSmsPermissionGranted(hasReadSms && hasReceiveSms)
    }

    LaunchedEffect(hasPhoneState) {
        viewModel.setPhonePermissionGranted(hasPhoneState)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val readGranted = permissions[Manifest.permission.READ_SMS] ?: false
        val receiveGranted = permissions[Manifest.permission.RECEIVE_SMS] ?: false
        viewModel.setSmsPermissionGranted(readGranted && receiveGranted)
    }

    val phonePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.READ_PHONE_STATE] ?: false
        viewModel.setPhonePermissionGranted(granted)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LumaBackground)
            .padding(horizontal = 20.dp)
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Spacer(modifier = Modifier.height(4.dp))

        // SMS Permission Status Card
        LumaSettingsCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SMS Monitoring",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (uiState.hasSmsPermission) CashFlowInGreen else CashFlowOutRed)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (uiState.hasSmsPermission) {
                    "Active and listening for financial messages. Parsed transactions will automatically populate the dashboard."
                } else {
                    "Permission is required to automatically capture incoming financial SMS notifications and display transaction summaries."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            if (!uiState.hasSmsPermission) {
                Button(
                    onClick = {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.READ_SMS,
                                Manifest.permission.RECEIVE_SMS
                            )
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LumaPrimary,
                        contentColor = LumaOnPrimary
                    ),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Grant SMS Permissions", fontWeight = FontWeight.Bold)
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFE6F4EA))
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "✓ Monitoring Active",
                        color = CashFlowInGreen,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        // Tracked M-PESA Line Card
        LumaSettingsCard {
            Text(
                text = "Tracked M-PESA Line",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Track money coming into one of your Safaricom numbers. On a dual-SIM phone, the app matches each M-PESA SMS to the SIM line it arrived on.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = uiState.trackedNumberInput,
                onValueChange = { viewModel.onTrackedNumberInputChange(it) },
                label = { Text("M-PESA number") },
                placeholder = { Text("0712 345 678", color = LumaOutline) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                colors = lumaTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            if (uiState.isTrackingConfigured) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = CashFlowInGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    val slotLabel = if (uiState.trackedSlot == TrackedLinePreferences.SLOT_UNSPECIFIED) {
                        "SIM not set"
                    } else {
                        "SIM ${uiState.trackedSlot + 1}"
                    }
                    Text(
                        text = "Tracking ${MsisdnNormalizer.format(uiState.trackedNumber)} • $slotLabel",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            uiState.trackingMessage?.let { message ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { viewModel.saveTrackedLine() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = LumaPrimary,
                    contentColor = LumaOnPrimary
                ),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (uiState.isTrackingConfigured) "Update Tracked Line" else "Save & Detect SIM",
                    fontWeight = FontWeight.Bold
                )
            }

            if (!uiState.hasPhonePermission) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        phonePermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.READ_PHONE_STATE,
                                Manifest.permission.READ_PHONE_NUMBERS
                            )
                        )
                    },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LumaPrimary),
                    border = BorderStroke(1.dp, LumaOutlineVariant),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Allow SIM detection", fontWeight = FontWeight.Medium)
                }
            }

            if (uiState.isTrackingConfigured &&
                uiState.trackedSlot == TrackedLinePreferences.SLOT_UNSPECIFIED
            ) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Which SIM holds this number?",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (0..1).forEach { slot ->
                        OutlinedButton(
                            onClick = { viewModel.selectTrackedSlot(slot) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = LumaPrimary),
                            border = BorderStroke(1.dp, LumaPrimary),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("SIM ${slot + 1}", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (uiState.isTrackingConfigured) {
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = { viewModel.clearTrackedLine() },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text("Remove tracked line", color = CashFlowOutRed)
                }
            }
        }

        // Google Sheet Sync Card
        LumaSettingsCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Google Sheet Sync",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    imageVector = Icons.Default.CloudUpload,
                    contentDescription = null,
                    tint = LumaPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Log money received on your tracked line to the contribution ledger, and money sent to the MoneyOut tab of the same sheet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sync money in",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Incoming payments to the contribution ledger",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.sheetSyncEnabled,
                    onCheckedChange = viewModel::onSheetSyncEnabledChange,
                    colors = lumaSwitchColors()
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sync money out",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Sent, paid and withdrawn money to the MoneyOut tab",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.sheetOutSyncEnabled,
                    onCheckedChange = viewModel::onSheetOutSyncEnabledChange,
                    colors = lumaSwitchColors()
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = uiState.sheetSyncUrl,
                onValueChange = viewModel::onSheetSyncUrlChange,
                label = { Text("Apps Script web app URL") },
                placeholder = { Text("https://script.google.com/macros/s/.../exec", color = LumaOutline) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                colors = lumaTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = uiState.sheetSyncSecret,
                onValueChange = viewModel::onSheetSyncSecretChange,
                label = { Text("Shared secret") },
                placeholder = { Text("Same value as SHARED_SECRET in the script", color = LumaOutline) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                colors = lumaTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            uiState.sheetSyncMessage?.let { message ->
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { viewModel.saveSheetSync() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LumaPrimary,
                        contentColor = LumaOnPrimary
                    ),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { viewModel.sendSheetSyncTestRow() },
                    enabled = !uiState.sheetSyncTesting,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LumaPrimary),
                    border = BorderStroke(1.dp, LumaPrimary),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (uiState.sheetSyncTesting) {
                        CircularProgressIndicator(
                            color = LumaPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Text("Test connection", fontWeight = FontWeight.Medium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Setup: open your Sheet → Extensions → Apps Script → paste contribution-ledger.gs → run Setup → Deploy → Web app (execute as you, access: anyone) → paste the URL and secret above.",
                style = MaterialTheme.typography.bodySmall,
                color = LumaOutline
            )
        }

        // Historical Data Import Card
        LumaSettingsCard {
            Text(
                text = "Import SMS History",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Scan existing SMS messages in your inbox to construct your historical financial profile.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))

            when (uiState.importStatus) {
                ImportStatus.IDLE -> {
                    Button(
                        onClick = {
                            if (uiState.hasSmsPermission) {
                                viewModel.triggerHistoricalSmsImport()
                            }
                        },
                        enabled = uiState.hasSmsPermission,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LumaPrimary,
                            contentColor = LumaOnPrimary
                        ),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Scan Inbox Now", fontWeight = FontWeight.Bold)
                    }
                }
                ImportStatus.RUNNING -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(color = LumaPrimary, modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            "Parsing messages...",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                ImportStatus.SUCCEEDED -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFE6F4EA))
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Successfully imported history!",
                            color = CashFlowInGreen,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                ImportStatus.FAILED -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Failed to complete import scan.",
                            color = CashFlowOutRed,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                        Button(
                            onClick = { viewModel.triggerHistoricalSmsImport() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LumaPrimary,
                                contentColor = LumaOnPrimary
                            ),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Retry Scan", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Supported Institutions
        LumaSettingsCard {
            Text(
                text = "Supported Providers",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "The application automatically detects and parses records from the following institutions:",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))

            val banks = listOf(
                "M-PESA (Safaricom Money)",
                "KCB (Kenya Commercial Bank)",
                "Equity Bank",
                "Co-operative Bank",
                "ABSA Bank",
                "NCBA Bank & Family Bank (MVP filters)"
            )

            banks.forEach { bank ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = "Checked",
                        tint = LumaPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = bank,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Database Actions (Reset)
        LumaSettingsCard {
            Text(
                text = "Danger Zone",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = CashFlowOutRed
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Deleting database will clear all parsed transactions, category mappings, and statistics. Since this is an offline-first app, this data cannot be recovered.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedButton(
                onClick = { showResetDialog = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = CashFlowOutRed),
                border = BorderStroke(1.dp, CashFlowOutRed),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Reset All Local Data", fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset Database?", color = MaterialTheme.colorScheme.onSurface) },
            text = {
                Text(
                    "This will permanently delete all parsed transaction records from your device.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllData()
                        showResetDialog = false
                    }
                ) {
                    Text("Reset", color = CashFlowOutRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = LumaSurfaceContainerLowest
        )
    }
}

@Composable
private fun LumaSettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = LumaSurfaceContainerLowest,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, LumaOutlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp), content = content)
    }
}

@Composable
private fun lumaTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    focusedBorderColor = LumaPrimary,
    unfocusedBorderColor = LumaOutlineVariant,
    focusedContainerColor = LumaSurfaceContainerLow,
    unfocusedContainerColor = LumaSurfaceContainerLow,
    focusedLabelColor = LumaPrimary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    cursorColor = LumaPrimary
)

@Composable
private fun lumaSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = LumaOnPrimary,
    checkedTrackColor = LumaPrimary,
    uncheckedThumbColor = LumaOutline,
    uncheckedTrackColor = LumaSurfaceContainerHigh,
    uncheckedBorderColor = LumaOutlineVariant
)
