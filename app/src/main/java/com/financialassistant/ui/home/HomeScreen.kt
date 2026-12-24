package com.financialassistant.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.financialassistant.data.entities.TransactionEntity
import com.financialassistant.ui.theme.*
import com.financialassistant.viewmodel.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onNavigateToTransactions: () -> Unit,
    onNavigateToDetails: (String) -> Unit,
    onNavigateToIncoming: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onSkipPurpose: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()

    if (uiState.isLoading) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(LumaBackground),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = LumaPrimary)
        }
    } else {
        val periodTotal = uiState.chartData.sumOf { it.amount }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(LumaBackground),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            uiState.pendingPurpose?.let { pending ->
                item {
                    PendingPurposeCard(
                        transaction = pending,
                        pendingCount = uiState.pendingPurposeCount,
                        onLabelClick = { onNavigateToDetails(pending.receiptNumber) },
                        onSkipClick = onSkipPurpose
                    )
                }
            }

            // Hero Deep-Plum Summary Card (Luma signature gradient)
            item {
                PeriodHeroCard(
                    reportType = uiState.reportType,
                    periodLabel = uiState.periodLabel,
                    totalAmount = periodTotal,
                    transactionCount = uiState.filteredTransactions.size,
                    onSeeAllClick = onNavigateToTransactions
                )
            }

            // Report Type Dropdown
            item {
                ReportTypeDropdown(
                    selectedType = uiState.reportType,
                    onTypeSelected = { viewModel.setReportType(it) }
                )
            }

            // Time Range Selector
            item {
                TimeRangeSelector(
                    selectedRange = uiState.timeRange,
                    onRangeSelected = { viewModel.setTimeRange(it) }
                )
            }

            // Bar Chart
            item {
                BarChartCard(
                    chartData = uiState.chartData,
                    selectedIndex = uiState.selectedBarIndex,
                    onBarSelected = { viewModel.setSelectedBar(it) }
                )
            }

            // Transaction Breakdown Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Transactions",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = uiState.periodLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onNavigateToTransactions) {
                        Text(
                            text = "See all",
                            style = MaterialTheme.typography.labelLarge,
                            color = LumaPrimary
                        )
                    }
                }
            }

            // Transaction List or Empty State
            if (uiState.filteredTransactions.isEmpty()) {
                item {
                    EmptyState()
                }
            } else {
                itemsIndexed(uiState.filteredTransactions) { _, transaction ->
                    TransactionRowItem(
                        transaction = transaction,
                        onClick = { onNavigateToDetails(transaction.receiptNumber) }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun PendingPurposeCard(
    transaction: TransactionEntity,
    pendingCount: Int,
    onLabelClick: () -> Unit,
    onSkipClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = LumaSecondaryContainer,
        border = BorderStroke(1.dp, LumaOutlineVariant.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Label this spending",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (pendingCount > 1) {
                    Text(
                        text = "+${pendingCount - 1} more",
                        style = MaterialTheme.typography.labelMedium,
                        color = LumaPrimary
                    )
                }
            }
            Text(
                text = String.format("KES %,.2f to %s", transaction.amount, transaction.recipient),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "What was this for? Adding a purpose makes spending reports accurate. Skip to leave it uncategorized without another prompt.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onLabelClick,
                    colors = ButtonDefaults.buttonColors(containerColor = LumaPrimary, contentColor = LumaOnPrimary),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Add purpose", fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onSkipClick) {
                    Text("Skip", color = LumaPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PeriodHeroCard(
    reportType: ReportType,
    periodLabel: String,
    totalAmount: Double,
    transactionCount: Int,
    onSeeAllClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(28.dp),
                ambientColor = LumaPrimary.copy(alpha = 0.28f),
                spotColor = LumaPrimary.copy(alpha = 0.28f)
            ),
        shape = RoundedCornerShape(28.dp),
        color = Color.Transparent
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(CardGradientStart, CardGradientMid, CardGradientEnd)
                    )
                )
                .padding(22.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.14f))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = reportType.label.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = LumaPrimaryFixed,
                                letterSpacing = 1.sp
                            )
                        )
                    }

                    Text(
                        text = periodLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = LumaOnPrimaryContainer
                    )
                }

                Column {
                    Text(
                        text = String.format("KES %,.2f", totalAmount),
                        style = MaterialTheme.typography.displayLarge.copy(fontSize = 32.sp),
                        color = LumaOnPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "$transactionCount ${if (transactionCount == 1) "entry" else "entries"} in selected view",
                        style = MaterialTheme.typography.bodySmall,
                        color = LumaOnPrimaryContainer
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .clickable { onSeeAllClick() }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Explore full activity",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = LumaOnPrimary
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = LumaOnPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportTypeDropdown(
    selectedType: ReportType,
    onTypeSelected: (ReportType) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded }
    ) {
        OutlinedTextField(
            value = selectedType.label,
            onValueChange = {},
            readOnly = true,
            label = { Text("Report Category") },
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                focusedBorderColor = LumaPrimary,
                unfocusedBorderColor = LumaOutlineVariant,
                focusedContainerColor = LumaSurfaceContainerLowest,
                unfocusedContainerColor = LumaSurfaceContainerLowest,
                focusedLabelColor = LumaPrimary,
                unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(),
            shape = RoundedCornerShape(16.dp)
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(LumaSurfaceContainerLowest)
        ) {
            ReportType.entries.forEach { type ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = type.label,
                            fontWeight = if (type == selectedType) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (type == selectedType) LumaPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        onTypeSelected(type)
                        expanded = false
                    },
                    leadingIcon = if (type == selectedType) {
                        {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = LumaPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else null
                )
            }
        }
    }
}

@Composable
fun TimeRangeSelector(
    selectedRange: TimeRange,
    onRangeSelected: (TimeRange) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(999.dp),
        color = LumaSurfaceContainerLow,
        border = BorderStroke(1.dp, LumaOutlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TimeRange.entries.forEach { range ->
                val isSelected = range == selectedRange
                val pillColor by animateColorAsState(
                    targetValue = if (isSelected) LumaPrimary else Color.Transparent,
                    animationSpec = tween(220),
                    label = "range_pill"
                )
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) LumaOnPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(220),
                    label = "range_text"
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(pillColor)
                        .clickable { onRangeSelected(range) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = range.label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = textColor
                    )
                }
            }
        }
    }
}

@Composable
fun BarChartCard(
    chartData: List<ChartBarData>,
    selectedIndex: Int,
    onBarSelected: (Int) -> Unit
) {
    val maxAmount = chartData.maxOfOrNull { it.amount } ?: 1.0
    val animatedProgress = remember { Animatable(0f) }

    LaunchedEffect(chartData) {
        animatedProgress.snapTo(0f)
        animatedProgress.animateTo(1f, animationSpec = tween(600))
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 4.dp,
                shape = RoundedCornerShape(24.dp),
                ambientColor = LumaPrimary.copy(alpha = 0.08f)
            ),
        color = LumaSurfaceContainerLowest,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, LumaOutlineVariant.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Spending Rhythm",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (selectedIndex < chartData.size && chartData[selectedIndex].amount > 0) {
                    val badgeText = String.format("KES %,.0f", chartData[selectedIndex].amount)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(LumaCreditBannerBg)
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = LumaPrimary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            val barColor = ChartBarLavender
            val barSelectedColor = LumaPrimary
            val barInactiveColor = LumaSurfaceContainerHigh
            val labelColor = LumaOutline

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
            ) {
                Canvas(
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (chartData.isEmpty()) return@Canvas

                    val barCount = chartData.size
                    val spacing = 12.dp.toPx()
                    val totalSpacing = spacing * (barCount + 1)
                    val barWidth = (size.width - totalSpacing) / barCount
                    val chartHeight = size.height - 30.dp.toPx()
                    val cornerRadius = 10.dp.toPx()

                    chartData.forEachIndexed { index, barData ->
                        val normalizedHeight = if (maxAmount > 0) {
                            (barData.amount / maxAmount * chartHeight * animatedProgress.value).toFloat()
                        } else 0f

                        val x = spacing + index * (barWidth + spacing)
                        val y = chartHeight - normalizedHeight

                        val color = when {
                            index == selectedIndex -> barSelectedColor
                            barData.amount > 0 -> barColor
                            else -> barInactiveColor
                        }

                        drawRoundRect(
                            color = color,
                            topLeft = Offset(x, y),
                            size = Size(barWidth, normalizedHeight.coerceAtLeast(6.dp.toPx())),
                            cornerRadius = CornerRadius(cornerRadius, cornerRadius)
                        )

                        if (index == selectedIndex && normalizedHeight > 0) {
                            drawRoundRect(
                                color = LumaPrimary.copy(alpha = 0.22f),
                                topLeft = Offset(x - 3.dp.toPx(), y - 3.dp.toPx()),
                                size = Size(barWidth + 6.dp.toPx(), normalizedHeight + 6.dp.toPx()),
                                cornerRadius = CornerRadius(cornerRadius + 3.dp.toPx(), cornerRadius + 3.dp.toPx()),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
                            )
                        }

                        drawContext.canvas.nativeCanvas.apply {
                            val paint = android.graphics.Paint().apply {
                                textSize = 12.sp.toPx()
                                textAlign = android.graphics.Paint.Align.CENTER
                                isAntiAlias = true
                                isFakeBoldText = index == selectedIndex
                            }
                            paint.color = (if (index == selectedIndex) LumaPrimary else labelColor).toArgb()
                            drawText(
                                barData.label,
                                x + barWidth / 2,
                                size.height,
                                paint
                            )
                        }
                    }
                }

                if (chartData.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        chartData.forEachIndexed { index, _ ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable { onBarSelected(index) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyState() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = LumaSurfaceContainerLowest,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, LumaOutlineVariant.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(LumaCreditBannerBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.BarChart,
                    contentDescription = null,
                    tint = LumaPrimary,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "No financial activity recorded\nfor this period.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun TransactionRowItem(transaction: TransactionEntity, onClick: () -> Unit) {
    val formatter = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
    val dateString = formatter.format(Date(transaction.timestamp))
    val isInflow = transaction.type == "RECEIVED"

    val icon: ImageVector
    val iconColor: Color
    val iconBg: Color

    if (isInflow) {
        icon = Icons.Rounded.ArrowDownward
        iconColor = CashFlowInGreen
        iconBg = Color(0xFFE6F4EA)
    } else {
        when (transaction.category) {
            "Groceries" -> {
                icon = Icons.Default.ShoppingCart
                iconColor = CategoryDiningFg
                iconBg = CategoryDiningBg
            }
            "Food" -> {
                icon = Icons.Default.Restaurant
                iconColor = CategoryDiningFg
                iconBg = CategoryDiningBg
            }
            "Transport" -> {
                icon = Icons.Default.DirectionsCar
                iconColor = CategoryTravelFg
                iconBg = CategoryTravelBg
            }
            "Utilities" -> {
                icon = Icons.Default.FlashOn
                iconColor = LumaPrimary
                iconBg = CategoryEssentialsBg
            }
            "Airtime" -> {
                icon = Icons.Default.PhoneAndroid
                iconColor = CategoryTravelFg
                iconBg = CategoryTravelBg
            }
            "Savings" -> {
                icon = Icons.Default.AccountBalanceWallet
                iconColor = LumaPrimary
                iconBg = LumaCreditBannerBg
            }
            "Entertainment" -> {
                icon = Icons.Default.Movie
                iconColor = LumaPrimary
                iconBg = CategoryEssentialsBg
            }
            else -> {
                icon = Icons.Default.ReceiptLong
                iconColor = LumaPrimary
                iconBg = LumaCreditBannerBg
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable { onClick() },
        color = LumaSurfaceContainerLowest,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, LumaOutlineVariant.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = transaction.category,
                    tint = iconColor,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = transaction.recipient,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "$dateString • ${transaction.provider}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = String.format("${if (isInflow) "+" else "-"}KES %,.2f", transaction.amount),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (isInflow) CashFlowInGreen else MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = transaction.category,
                    style = MaterialTheme.typography.labelSmall,
                    color = LumaOutline
                )
            }
        }
    }
}
