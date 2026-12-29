package com.omdkirana.app.feature.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.omdkirana.app.R
import com.omdkirana.app.core.common.LocaleHelper
import com.omdkirana.app.core.common.SecurityUtils
import com.omdkirana.app.core.common.TimeUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.database.entity.AppSettingsEntity
import com.omdkirana.app.core.ui.components.AppTopBar
import com.omdkirana.app.core.ui.components.ConfirmationDialog
import com.omdkirana.app.core.ui.components.SecondaryButton
import com.omdkirana.app.core.ui.components.SectionHeader
import com.omdkirana.app.core.ui.theme.ErrorRed
import com.omdkirana.app.core.ui.theme.PrimaryGreen
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    container: AppContainer,
    shopId: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.shopRepository.observeSettings()
        .collectAsState(initial = AppSettingsEntity())
    val shop by container.shopRepository.observeShop(shopId).collectAsState(initial = null)
    val devices by container.shopRepository.observeDevices(shopId).collectAsState(initial = emptyList())
    val users by container.shopRepository.observeUsers(shopId).collectAsState(initial = emptyList())
    val authUser by container.authManager.observeAuthUser().collectAsState(initial = null)

    var showLanguageDialog by remember { mutableStateOf(false) }
    var showShopProfileDialog by remember { mutableStateOf(false) }
    var showPinSetupDialog by remember { mutableStateOf(false) }
    var showAuthDialog by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var pendingRestoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingRestoreUri = uri
        }
    }

    Scaffold(
        topBar = { AppTopBar(title = stringResource(R.string.settings), onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            statusBanner?.let { msg ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(msg, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            item {
                SectionHeader(title = stringResource(R.string.shop_and_language))
                SettingCard {
                    SettingRow(
                        title = stringResource(R.string.shop_profile),
                        subtitle = shop?.name ?: "",
                        onClick = { showShopProfileDialog = true }
                    )
                    SettingRow(
                        title = stringResource(R.string.language),
                        subtitle = when (settings?.languageCode) {
                            "mr" -> "मराठी (Marathi)"
                            "hi" -> "हिन्दी (Hindi)"
                            else -> "English"
                        },
                        onClick = { showLanguageDialog = true }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(R.string.dark_theme), style = MaterialTheme.typography.bodyLarge)
                        Switch(
                            checked = settings?.darkThemeEnabled == true,
                            onCheckedChange = { enabled ->
                                scope.launch { container.shopRepository.updateDarkTheme(enabled) }
                            }
                        )
                    }
                }
            }

            item {
                SectionHeader(title = stringResource(R.string.devices_and_users))
                SettingCard {
                    Text(stringResource(R.string.registered_devices), style = MaterialTheme.typography.titleMedium)
                    devices.forEach { d ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(d.deviceName + if (d.isCurrentDevice) " (This device)" else "")
                                Text(
                                    if (d.isRevoked) "Revoked" else "Active",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (d.isRevoked) ErrorRed else PrimaryGreen
                                )
                            }
                            if (!d.isCurrentDevice && !d.isRevoked) {
                                TextButton(onClick = {
                                    scope.launch { container.shopRepository.revokeDevice(d.id) }
                                }) {
                                    Text(stringResource(R.string.revoke), color = ErrorRed)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("${stringResource(R.string.users)}: ${users.size}", style = MaterialTheme.typography.bodyMedium)
                }
            }

            item {
                SectionHeader(title = stringResource(R.string.cloud_account_title))
                SettingCard {
                    val user = authUser
                    if (user == null) {
                        Text(
                            text = stringResource(R.string.cloud_signed_out_status),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SecondaryButton(
                            text = stringResource(R.string.sign_in_or_register),
                            onClick = { showAuthDialog = true },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.cloud_signed_in_as, user.email ?: user.uid),
                            style = MaterialTheme.typography.titleMedium,
                            color = PrimaryGreen
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SecondaryButton(
                                text = stringResource(R.string.bootstrap_cloud_shop),
                                onClick = {
                                    scope.launch {
                                        val s = shop ?: container.shopRepository.getShop(shopId)
                                        if (s != null) {
                                            val res = container.authManager.bootstrapShopOwner(s)
                                            val currentDev = settings?.currentDeviceId?.let {
                                                container.shopRepository.getDevice(it)
                                            }
                                            if (res.isSuccess && currentDev != null) {
                                                container.authManager.registerDeviceInCloud(s.id, currentDev)
                                                container.syncCoordinator.enqueueImmediateSync()
                                            }
                                            statusBanner = if (res.isSuccess) {
                                                "Cloud shop verified & sync started."
                                            } else {
                                                "Cloud bootstrap failed: ${res.exceptionOrNull()?.message}"
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            SecondaryButton(
                                text = stringResource(R.string.logout),
                                onClick = { showLogoutConfirm = true },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            item {
                SectionHeader(title = stringResource(R.string.backup_and_sync))
                SettingCard {
                    val cloudConfigured = container.cloudGateway.isFirebaseConfigured()
                    Text(
                        text = if (cloudConfigured) stringResource(R.string.cloud_sync_ready)
                        else stringResource(R.string.cloud_sync_offline_notice),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val lastBackup = settings?.lastBackupAt ?: 0L
                    if (lastBackup > 0L) {
                        Text(
                            text = "${stringResource(R.string.last_backup)}: ${TimeUtils.formatDateTime(lastBackup)}",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SecondaryButton(
                            text = stringResource(R.string.sync_now),
                            onClick = {
                                container.syncCoordinator.enqueueImmediateSync()
                                statusBanner = "Sync scheduled in background."
                            },
                            modifier = Modifier.weight(1f)
                        )
                        SecondaryButton(
                            text = stringResource(R.string.export_backup),
                            onClick = {
                                scope.launch {
                                    val file = container.backupManager.createEncryptedBackup(shopId)
                                    container.shopRepository.updateLastBackup(System.currentTimeMillis())
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        file
                                    )
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/octet-stream"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(share, "Save OMD Kirana Backup"))
                                    statusBanner = "Encrypted backup created: ${file.name}"
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    SecondaryButton(
                        text = stringResource(R.string.restore_backup),
                        onClick = { restoreLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item {
                SectionHeader(title = stringResource(R.string.security))
                SettingCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.app_lock), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.app_lock_subtitle),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings?.appLockEnabled == true,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    showPinSetupDialog = true
                                } else {
                                    scope.launch {
                                        container.shopRepository.updateAppLock(enabled = false, pinHash = "", biometric = false)
                                    }
                                }
                            }
                        )
                    }
                }
            }

            item {
                SectionHeader(title = stringResource(R.string.about_title))
                SettingCard {
                    Text(stringResource(R.string.app_name) + " v1.0.0", style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.about_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    pendingRestoreUri?.let { uri ->
        ConfirmationDialog(
            title = stringResource(R.string.restore_confirm_title),
            message = stringResource(R.string.restore_confirm_message),
            confirmText = stringResource(R.string.restore_backup),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                pendingRestoreUri = null
                scope.launch {
                    try {
                        val summary = container.backupManager.restoreFromUri(uri)
                        statusBanner = "Restored ${summary.shopName}: ${summary.productsRestored} products, ${summary.customersRestored} customers, ${summary.salesRestored} bills."
                    } catch (e: Exception) {
                        statusBanner = "Restore failed: ${e.message ?: "Invalid backup file"}"
                    }
                }
            },
            onDismiss = { pendingRestoreUri = null }
        )
    }

    if (showLogoutConfirm) {
        ConfirmationDialog(
            title = stringResource(R.string.logout),
            message = stringResource(R.string.logout_confirm_message),
            confirmText = stringResource(R.string.logout),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                container.authManager.signOut()
                showLogoutConfirm = false
                statusBanner = "Signed out. Local offline POS continues working."
            },
            onDismiss = { showLogoutConfirm = false }
        )
    }

    if (showAuthDialog) {
        var isRegisterMode by remember { mutableStateOf(false) }
        var email by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var authError by remember { mutableStateOf<String?>(null) }
        var isBusy by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!isBusy) showAuthDialog = false },
            title = {
                Text(
                    if (isRegisterMode) stringResource(R.string.register_account)
                    else stringResource(R.string.sign_in)
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it; authError = null },
                        label = { Text(stringResource(R.string.email)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; authError = null },
                        label = { Text(stringResource(R.string.password)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    authError?.let { err ->
                        Text(err, color = ErrorRed, style = MaterialTheme.typography.bodyMedium)
                    }
                    TextButton(onClick = { isRegisterMode = !isRegisterMode; authError = null }) {
                        Text(
                            if (isRegisterMode) stringResource(R.string.already_have_account)
                            else stringResource(R.string.need_new_account)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy && email.isNotBlank() && password.length >= 6,
                    onClick = {
                        isBusy = true
                        authError = null
                        scope.launch {
                            val result = if (isRegisterMode) {
                                container.authManager.registerWithEmail(email, password)
                            } else {
                                container.authManager.loginWithEmail(email, password)
                            }
                            if (result.isSuccess) {
                                val fbUser = result.getOrNull()!!
                                container.shopRepository.linkFirebaseAccountToCurrentUser(
                                    fbUser.uid,
                                    fbUser.email.orEmpty()
                                )
                                val s = shop ?: container.shopRepository.getShop(shopId)
                                val bootstrapMsg = if (s != null) {
                                    val bs = container.authManager.bootstrapShopOwner(s)
                                    val dev = settings?.currentDeviceId?.let { container.shopRepository.getDevice(it) }
                                    if (bs.isSuccess && dev != null) {
                                        container.authManager.registerDeviceInCloud(s.id, dev)
                                        container.syncCoordinator.enqueueImmediateSync()
                                        "Signed in and shop registered in cloud."
                                    } else if (bs.isSuccess) {
                                        "Signed in and shop registered in cloud."
                                    } else {
                                        "Signed in. Cloud shop setup pending: ${bs.exceptionOrNull()?.message}"
                                    }
                                } else {
                                    "Signed in as ${fbUser.email}."
                                }
                                isBusy = false
                                showAuthDialog = false
                                statusBanner = bootstrapMsg
                            } else {
                                isBusy = false
                                val ex = result.exceptionOrNull()
                                if (isRegisterMode && ex is com.google.firebase.auth.FirebaseAuthUserCollisionException) {
                                    isRegisterMode = false
                                    authError = "Account already exists. Switched to Sign In — tap Sign In to continue and retry shop setup."
                                } else {
                                    authError = ex?.localizedMessage ?: "Authentication failed"
                                }
                            }
                        }
                    }
                ) {
                    Text(
                        if (isRegisterMode) stringResource(R.string.register_account)
                        else stringResource(R.string.sign_in)
                    )
                }
            },
            dismissButton = {
                TextButton(enabled = !isBusy, onClick = { showAuthDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showPinSetupDialog) {
        var pinInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPinSetupDialog = false },
            title = { Text(stringResource(R.string.set_app_pin)) },
            text = {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { if (it.length <= 6 && it.all { ch -> ch.isDigit() }) pinInput = it },
                    label = { Text(stringResource(R.string.enter_4_digit_pin)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = pinInput.length >= 4,
                    onClick = {
                        scope.launch {
                            container.shopRepository.updateAppLock(
                                enabled = true,
                                pinHash = SecurityUtils.hashPin(pinInput),
                                biometric = true
                            )
                            showPinSetupDialog = false
                            statusBanner = "App Lock enabled."
                        }
                    }
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showPinSetupDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(stringResource(R.string.language)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "en" to "English",
                        "mr" to "मराठी (Marathi)",
                        "hi" to "हिन्दी (Hindi)"
                    ).forEach { (code, label) ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        container.shopRepository.updateLanguage(code)
                                        LocaleHelper.applyLanguage(code)
                                        showLanguageDialog = false
                                    }
                                },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Text(label, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) { Text(stringResource(R.string.close)) }
            }
        )
    }

    if (showShopProfileDialog && shop != null) {
        var name by remember { mutableStateOf(shop!!.name) }
        var phone by remember { mutableStateOf(shop!!.phone) }
        var address by remember { mutableStateOf(shop!!.address) }
        var upi by remember { mutableStateOf(shop!!.upiId) }
        var footer by remember { mutableStateOf(shop!!.invoiceFooter) }

        AlertDialog(
            onDismissRequest = { showShopProfileDialog = false },
            title = { Text(stringResource(R.string.shop_profile)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.shop_name)) }, singleLine = true)
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text(stringResource(R.string.phone_number)) }, singleLine = true)
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text(stringResource(R.string.shop_address_optional)) })
                    OutlinedTextField(value = upi, onValueChange = { upi = it }, label = { Text(stringResource(R.string.upi_id_optional)) }, singleLine = true)
                    OutlinedTextField(value = footer, onValueChange = { footer = it }, label = { Text(stringResource(R.string.invoice_footer)) }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        container.shopRepository.updateShopProfile(
                            shop!!.copy(name = name, phone = phone, address = address, upiId = upi, invoiceFooter = footer)
                        )
                        showShopProfileDialog = false
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showShopProfileDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun SettingCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            content()
        }
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (subtitle.isNotBlank()) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
