package com.financialassistant.ui.transactions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.financialassistant.ui.home.TransactionRowItem
import com.financialassistant.ui.theme.*
import com.financialassistant.viewmodel.SortOption
import com.financialassistant.viewmodel.TransactionsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionsScreen(
    viewModel: TransactionsViewModel,
    onNavigateToDetails: (String) -> Unit,
    onNavigateBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    var showSortMenu by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LumaBackground)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Search + Sort Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = { viewModel.onSearchQueryChanged(it) },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        "Search receipt, merchant or category...",
                        color = LumaOutline
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = "Search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                            Icon(
                                Icons.Default.Clear,
                                contentDescription = "Clear",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    focusedContainerColor = LumaSurfaceContainerLowest,
                    unfocusedContainerColor = LumaSurfaceContainerLowest,
                    focusedBorderColor = LumaPrimary,
                    unfocusedBorderColor = LumaOutlineVariant,
                    cursorColor = LumaPrimary
                ),
                shape = RoundedCornerShape(16.dp),
                singleLine = true
            )

            Box {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = LumaSurfaceContainerLowest,
                    border = BorderStroke(1.dp, LumaOutlineVariant),
                    modifier = Modifier.size(54.dp)
                ) {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(
                            imageVector = Icons.Default.Sort,
                            contentDescription = "Sort",
                            tint = LumaPrimary
                        )
                    }
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false },
                    modifier = Modifier.background(LumaSurfaceContainerLowest)
                ) {
                    DropdownMenuItem(
                        text = { Text("Date (Newest First)") },
                        onClick = {
                            viewModel.onSortOptionChanged(SortOption.DATE_DESC)
                            showSortMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Date (Oldest First)") },
                        onClick = {
                            viewModel.onSortOptionChanged(SortOption.DATE_ASC)
                            showSortMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Amount (Highest First)") },
                        onClick = {
                            viewModel.onSortOptionChanged(SortOption.AMOUNT_DESC)
                            showSortMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Amount (Lowest First)") },
                        onClick = {
                            viewModel.onSortOptionChanged(SortOption.AMOUNT_ASC)
                            showSortMenu = false
                        }
                    )
                }
            }
        }

        // Horizontal Categories Scroll
        val categoryScrollState = rememberScrollState()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(categoryScrollState),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = uiState.selectedCategory == null && !uiState.unlabeledOnly,
                onClick = {
                    viewModel.onUnlabeledOnlyChanged(false)
                    viewModel.onCategorySelected(null)
                },
                label = { Text("All", fontWeight = FontWeight.Medium) },
                shape = RoundedCornerShape(999.dp),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = LumaSurfaceContainerLowest,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = LumaPrimary,
                    selectedLabelColor = LumaOnPrimary
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = uiState.selectedCategory == null && !uiState.unlabeledOnly,
                    borderColor = LumaOutlineVariant,
                    selectedBorderColor = LumaPrimary
                )
            )

            FilterChip(
                selected = uiState.unlabeledOnly,
                onClick = { viewModel.onUnlabeledOnlyChanged(!uiState.unlabeledOnly) },
                label = { Text("Unlabeled", fontWeight = FontWeight.Medium) },
                shape = RoundedCornerShape(999.dp),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = LumaSurfaceContainerLowest,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = LumaPrimary,
                    selectedLabelColor = LumaOnPrimary
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = uiState.unlabeledOnly,
                    borderColor = LumaOutlineVariant,
                    selectedBorderColor = LumaPrimary
                )
            )

            uiState.categories.forEach { category ->
                val isSelected = uiState.selectedCategory == category.name
                FilterChip(
                    selected = isSelected,
                    onClick = { viewModel.onCategorySelected(if (isSelected) null else category.name) },
                    label = { Text(category.name, fontWeight = FontWeight.Medium) },
                    shape = RoundedCornerShape(999.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = LumaSurfaceContainerLowest,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedContainerColor = LumaPrimary,
                        selectedLabelColor = LumaOnPrimary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = LumaOutlineVariant,
                        selectedBorderColor = LumaPrimary
                    )
                )
            }
        }

        // Results Listing
        if (uiState.transactions.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(LumaCreditBannerBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Inbox,
                            contentDescription = "Empty",
                            tint = LumaPrimary,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "No matching transactions found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(
                    items = uiState.transactions,
                    key = { it.id }
                ) { transaction ->
                    TransactionRowItem(
                        transaction = transaction,
                        onClick = { onNavigateToDetails(transaction.receiptNumber) }
                    )
                }
            }
        }
    }
}
