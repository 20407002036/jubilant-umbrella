package com.financialassistant.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CallReceived
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StackedBarChart
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CallReceived
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.StackedBarChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.financialassistant.ui.theme.LumaOnPrimary
import com.financialassistant.ui.theme.LumaOutline
import com.financialassistant.ui.theme.LumaPrimary
import com.financialassistant.ui.theme.LumaPrimaryContainer
import com.financialassistant.ui.theme.LumaSecondary
import com.financialassistant.ui.theme.LumaSurfaceContainerLowest

enum class AppTab(
    val route: String,
    val label: String,
    val topBarTitle: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    REPORTS(
        route = "home",
        label = "Reports",
        topBarTitle = "Financial Reports",
        selectedIcon = Icons.Rounded.StackedBarChart,
        unselectedIcon = Icons.Outlined.StackedBarChart,
    ),
    ACTIVITY(
        route = "transactions",
        label = "Activity",
        topBarTitle = "All Transactions",
        selectedIcon = Icons.Rounded.ReceiptLong,
        unselectedIcon = Icons.Outlined.ReceiptLong,
    ),
    MY_LINES(
        route = "incoming",
        label = "My Lines",
        topBarTitle = "Tracked Lines",
        selectedIcon = Icons.Rounded.CallReceived,
        unselectedIcon = Icons.Outlined.CallReceived,
    ),
    SETTINGS(
        route = "settings",
        label = "Settings",
        topBarTitle = "Settings & Sync",
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
    );

    companion object {
        fun fromRoute(route: String?): AppTab? = entries.firstOrNull { it.route == route }
    }
}

@Composable
fun LumaAppTopBar(
    currentTab: AppTab,
    modifier: Modifier = Modifier,
    trailingContent: @Composable () -> Unit = {},
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = LumaSurfaceContainerLowest.copy(alpha = 0.94f),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(64.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(LumaPrimary, LumaPrimaryContainer)
                            )
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccountBalanceWallet,
                        contentDescription = null,
                        tint = LumaOnPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        text = "JUBILANT UMBRELLA",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = LumaSecondary,
                            letterSpacing = 1.4.sp,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = currentTab.topBarTitle,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            trailingContent()
        }
    }
}

@Composable
fun LumaAppBottomNavBar(
    currentTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = LumaSurfaceContainerLowest.copy(alpha = 0.96f),
        shadowElevation = 10.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(76.dp)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppTab.entries.forEach { tab ->
                val selected = tab == currentTab
                val pillColor by animateColorAsState(
                    targetValue = if (selected) LumaPrimary else Color.Transparent,
                    animationSpec = tween(220),
                    label = "nav_pill",
                )
                val contentColor by animateColorAsState(
                    targetValue = if (selected) LumaOnPrimary else LumaOutline,
                    animationSpec = tween(220),
                    label = "nav_content",
                )

                val icon = if (selected) tab.selectedIcon else tab.unselectedIcon

                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .width(74.dp)
                        .height(50.dp)
                        .then(
                            if (selected) {
                                Modifier.shadow(
                                    elevation = 8.dp,
                                    shape = RoundedCornerShape(999.dp),
                                    ambientColor = LumaPrimary.copy(alpha = 0.35f),
                                    spotColor = LumaPrimary.copy(alpha = 0.35f),
                                )
                            } else {
                                Modifier
                            }
                        )
                        .clip(RoundedCornerShape(999.dp))
                        .background(pillColor)
                        .clickable { onSelectTab(tab) },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = tab.label,
                            tint = contentColor,
                            modifier = Modifier.size(21.dp),
                        )
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = contentColor,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                fontSize = 10.sp,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
