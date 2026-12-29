package com.omdkirana.app.feature.more

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.omdkirana.app.R
import com.omdkirana.app.core.ui.components.SectionHeader
import com.omdkirana.app.core.ui.theme.DeepGreen

@Composable
fun MoreScreen(
    onOpenCustomers: () -> Unit,
    onOpenPurchases: () -> Unit,
    onOpenSuppliers: () -> Unit,
    onOpenExpenses: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMasterCatalog: () -> Unit = {}
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(stringResource(R.string.nav_more), style = MaterialTheme.typography.titleLarge)
        }

        item {
            SectionHeader(title = stringResource(R.string.section_business))
        }
        item {
            MoreMenuItem(
                icon = Icons.Default.People,
                title = stringResource(R.string.customers_khata),
                subtitle = stringResource(R.string.customers_subtitle),
                onClick = onOpenCustomers
            )
        }
        item {
            MoreMenuItem(
                icon = Icons.Default.ShoppingBag,
                title = "Maharashtra Master Catalogue & Buy List",
                subtitle = "Browse 80+ Kirana items, add to stock, or build restock list",
                onClick = onOpenMasterCatalog
            )
        }
        item {
            MoreMenuItem(
                icon = Icons.Default.ShoppingBag,
                title = stringResource(R.string.purchases),
                subtitle = stringResource(R.string.purchases_subtitle),
                onClick = onOpenPurchases
            )
        }
        item {
            MoreMenuItem(
                icon = Icons.Default.LocalShipping,
                title = stringResource(R.string.suppliers),
                subtitle = stringResource(R.string.suppliers_subtitle),
                onClick = onOpenSuppliers
            )
        }
        item {
            MoreMenuItem(
                icon = Icons.Default.Receipt,
                title = stringResource(R.string.expenses),
                subtitle = stringResource(R.string.expenses_subtitle),
                onClick = onOpenExpenses
            )
        }

        item {
            SectionHeader(title = stringResource(R.string.section_reports_settings))
        }
        item {
            MoreMenuItem(
                icon = Icons.Default.Assessment,
                title = stringResource(R.string.reports),
                subtitle = stringResource(R.string.reports_subtitle),
                onClick = onOpenReports
            )
        }
        item {
            MoreMenuItem(
                icon = Icons.Default.Settings,
                title = stringResource(R.string.settings),
                subtitle = stringResource(R.string.settings_subtitle),
                onClick = onOpenSettings
            )
        }
    }
}

@Composable
private fun MoreMenuItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = DeepGreen, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
