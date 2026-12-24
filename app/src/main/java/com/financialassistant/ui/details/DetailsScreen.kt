package com.financialassistant.ui.details

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.financialassistant.ui.theme.*
import com.financialassistant.viewmodel.DetailsViewModel
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailsScreen(
    receiptNumber: String,
    viewModel: DetailsViewModel,
    onNavigateBack: () -> Unit
) {
    val transaction by viewModel.transaction.collectAsState()
    val note by viewModel.note.collectAsState()
    val message by viewModel.message.collectAsState()
    val busy by viewModel.busy.collectAsState()
    var showDeleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(receiptNumber) {
        viewModel.load(receiptNumber)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Transaction Details",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showDeleteDialog = true }) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete",
                            tint = CashFlowOutRed
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = LumaSurfaceContainerLowest)
            )
        },
        containerColor = LumaBackground
    ) { innerPadding ->
        if (transaction == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LumaBackground),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = LumaPrimary)
            }
        } else {
            val currentTx = transaction!!
            val isInflow = currentTx.type == "RECEIVED"
            val isOutflow = !isInflow && currentTx.type != "UNKNOWN"
            val formatter = SimpleDateFormat("EEEE, dd MMMM yyyy 'at' hh:mm a", Locale.getDefault())
            val dateStr = formatter.format(Date(currentTx.timestamp))

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 20.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Spacer(modifier = Modifier.height(4.dp))

                // Header amount card
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                if (isInflow) Color(0xFFE6F4EA)
                                else CategoryDiningBg
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isInflow) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                            contentDescription = currentTx.type,
                            tint = if (isInflow) CashFlowInGreen else CashFlowOutRed,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = String.format("${if (isInflow) "+" else "-"}KES %,.2f", currentTx.amount),
                        style = MaterialTheme.typography.displayLarge.copy(fontSize = 34.sp),
                        color = if (isInflow) CashFlowInGreen else MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = currentTx.recipient,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(LumaSecondaryContainer)
                            .padding(horizontal = 14.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = currentTx.category,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = LumaOnSecondaryFixed
                        )
                    }
                }

                // Transaction parameters card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = LumaSurfaceContainerLowest,
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, LumaOutlineVariant.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        DetailItem(label = "Date & Time", value = dateStr)
                        DetailItem(label = "Financial Institution", value = currentTx.provider)
                        DetailItem(label = "Reference / Receipt No.", value = currentTx.receiptNumber)
                        DetailItem(label = "Transaction Fee", value = String.format("KES %,.2f", currentTx.fee))
                        DetailItem(label = "Post-Transaction Balance", value = String.format("KES %,.2f", currentTx.balance))
                    }
                }

                // Purpose / note card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = LumaSurfaceContainerLowest,
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, LumaOutlineVariant.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = if (isOutflow) "What was this for?" else "Private note",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (isOutflow) {
                            Text(
                                text = "Add a purpose and it will be saved to the MoneyOut tab in your sheet. This helps spending reports be accurate.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            val suggestions = viewModel.suggestionsFor(currentTx)
                            if (suggestions.isNotEmpty()) {
                                Text(
                                    text = "Suggestions",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    suggestions.forEach { suggestion ->
                                        AssistChip(
                                            onClick = { viewModel.applySuggestion(suggestion) },
                                            label = { Text(suggestion) }
                                        )
                                    }
                                }
                            }
                        }
                        OutlinedTextField(
                            value = note,
                            onValueChange = viewModel::onNoteChanged,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("e.g. Groceries, transport, rent...", color = LumaOutline) },
                            minLines = 3,
                            maxLines = 5,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                focusedBorderColor = LumaPrimary,
                                unfocusedBorderColor = LumaOutlineVariant,
                                focusedContainerColor = LumaSurfaceContainerLow,
                                unfocusedContainerColor = LumaSurfaceContainerLow,
                                cursorColor = LumaPrimary
                            ),
                            shape = RoundedCornerShape(14.dp)
                        )
                        Button(
                            onClick = viewModel::saveNote,
                            enabled = !busy && note.trim() != currentTx.note,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LumaPrimary,
                                contentColor = LumaOnPrimary
                            ),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (busy) "Saving..." else "Save purpose",
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (isOutflow && currentTx.note.isBlank()) {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                TextButton(
                                    onClick = {
                                        viewModel.skip()
                                        onNavigateBack()
                                    }
                                ) {
                                    Text("Not now", color = LumaPrimary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(
                                            if (currentTx.syncedAt > 0L) CashFlowInGreen else LumaOutline
                                        )
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (currentTx.syncedAt > 0L) "Synced to sheet" else "Not synced yet",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = viewModel::syncNow) {
                                Text("Sync now", color = LumaPrimary, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        message?.let { text ->
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Original SMS Display
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "ORIGINAL SMS SOURCE",
                        style = MaterialTheme.typography.labelSmall,
                        color = LumaSecondary,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(
                                RoundedCornerShape(
                                    topStart = 18.dp,
                                    topEnd = 18.dp,
                                    bottomStart = 18.dp,
                                    bottomEnd = 4.dp
                                )
                            )
                            .background(LumaCreditBannerBg)
                            .padding(16.dp)
                    ) {
                        Text(
                            text = currentTx.originalSms,
                            style = MaterialTheme.typography.bodyMedium,
                            color = LumaOnSecondaryFixed,
                            lineHeight = 22.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(28.dp))
            }
        }
    }

    if (showDeleteDialog && transaction != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete Transaction", color = MaterialTheme.colorScheme.onSurface) },
            text = {
                Text(
                    "Are you sure you want to delete this transaction record? This action cannot be undone.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        viewModel.delete(onNavigateBack)
                    }
                ) {
                    Text("Delete", color = CashFlowOutRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = LumaSurfaceContainerLowest
        )
    }
}

@Composable
fun DetailItem(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End
        )
    }
}
