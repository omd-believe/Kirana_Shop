package com.omdkirana.app.feature.onboarding

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.omdkirana.app.R
import com.omdkirana.app.core.common.LocaleHelper
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.ProductUnits
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.ui.components.PrimaryButton
import com.omdkirana.app.core.ui.components.SecondaryButton
import com.omdkirana.app.core.ui.theme.DeepGreen
import com.omdkirana.app.core.ui.theme.PrimaryGreen
import com.omdkirana.app.core.ui.theme.SoftGreen
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    container: AppContainer,
    onCompleted: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }
    var selectedLang by remember { mutableStateOf("en") }
    var shopName by remember { mutableStateOf("") }
    var shopPhone by remember { mutableStateOf("") }
    var shopAddress by remember { mutableStateOf("") }
    var upiId by remember { mutableStateOf("") }
    var ownerName by remember { mutableStateOf("") }
    var deviceName by remember { mutableStateOf("${Build.MANUFACTURER} ${Build.MODEL}") }
    var cloudEmail by remember { mutableStateOf("") }
    var cloudPassword by remember { mutableStateOf("") }

    // Optional initial product
    var firstProdName by remember { mutableStateOf("") }
    var firstProdPrice by remember { mutableStateOf("") }
    var firstProdStock by remember { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }

    fun finishOnboarding(addSampleProduct: Boolean) {
        if (isSaving) return
        isSaving = true
        scope.launch {
            val shop = container.shopRepository.completeOnboarding(
                shopName = shopName.ifBlank { "OMD Kirana Store" },
                ownerName = ownerName.ifBlank { "Owner" },
                phone = shopPhone,
                address = shopAddress,
                upiId = upiId,
                deviceName = deviceName,
                languageCode = selectedLang
            )
            if (addSampleProduct && firstProdName.isNotBlank()) {
                val pricePaise = MoneyUtils.parseRupeesToPaise(firstProdPrice) ?: 0L
                val stockMillis = QuantityUtils.parseQuantityToMillis(firstProdStock) ?: 10000L
                container.inventoryRepository.saveProduct(
                    shopId = shop.id,
                    name = firstProdName,
                    barcode = "",
                    categoryName = "General",
                    unit = ProductUnits.PCS,
                    purchasePricePaise = 0L,
                    sellingPricePaise = pricePaise,
                    initialStockMillis = stockMillis,
                    minStockMillis = 5000L
                )
            }
            if (cloudEmail.isNotBlank() && cloudPassword.length >= 6) {
                val authRes = container.authManager.registerWithEmail(cloudEmail, cloudPassword)
                val fbUser = authRes.getOrNull()
                if (fbUser != null) {
                    container.shopRepository.linkFirebaseAccountToCurrentUser(fbUser.uid, fbUser.email.orEmpty())
                    container.authManager.bootstrapShopOwner(shop)
                }
            }
            LocaleHelper.applyLanguage(selectedLang)
            isSaving = false
            onCompleted()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = "${step + 1} / 5",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                when (step) {
                    0 -> {
                        Spacer(Modifier.height(24.dp))
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = SoftGreen,
                            modifier = Modifier.size(72.dp)
                        ) {
                            Icon(
                                Icons.Default.Storefront,
                                contentDescription = null,
                                tint = DeepGreen,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                        Text(
                            text = stringResource(R.string.onboarding_welcome_title),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.onboarding_welcome_subtitle),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    1 -> {
                        Text(
                            text = stringResource(R.string.onboarding_choose_language),
                            style = MaterialTheme.typography.headlineMedium
                        )
                        val languages = listOf(
                            Triple("en", "English", "English"),
                            Triple("mr", "मराठी", "Marathi"),
                            Triple("hi", "हिन्दी", "Hindi")
                        )
                        languages.forEach { (code, nativeName, engName) ->
                            val selected = selectedLang == code
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedLang = code
                                        LocaleHelper.applyLanguage(code)
                                    },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) SoftGreen else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) PrimaryGreen else MaterialTheme.colorScheme.outline
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(nativeName, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            engName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (selected) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = PrimaryGreen)
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        Text(
                            text = stringResource(R.string.onboarding_shop_info),
                            style = MaterialTheme.typography.headlineMedium
                        )
                        OutlinedTextField(
                            value = shopName,
                            onValueChange = { shopName = it },
                            label = { Text(stringResource(R.string.shop_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = shopPhone,
                            onValueChange = { shopPhone = it },
                            label = { Text(stringResource(R.string.phone_number)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = shopAddress,
                            onValueChange = { shopAddress = it },
                            label = { Text(stringResource(R.string.shop_address_optional)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = upiId,
                            onValueChange = { upiId = it },
                            label = { Text(stringResource(R.string.upi_id_optional)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    3 -> {
                        Text(
                            text = stringResource(R.string.onboarding_owner_device),
                            style = MaterialTheme.typography.headlineMedium
                        )
                        OutlinedTextField(
                            value = ownerName,
                            onValueChange = { ownerName = it },
                            label = { Text(stringResource(R.string.owner_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = deviceName,
                            onValueChange = { deviceName = it },
                            label = { Text(stringResource(R.string.device_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = stringResource(R.string.onboarding_device_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = cloudEmail,
                            onValueChange = { cloudEmail = it },
                            label = { Text(stringResource(R.string.cloud_email_optional)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = cloudPassword,
                            onValueChange = { cloudPassword = it },
                            label = { Text(stringResource(R.string.cloud_password_optional)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    4 -> {
                        Text(
                            text = stringResource(R.string.onboarding_first_product),
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = stringResource(R.string.onboarding_first_product_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = firstProdName,
                            onValueChange = { firstProdName = it },
                            label = { Text(stringResource(R.string.product_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = firstProdPrice,
                            onValueChange = { firstProdPrice = it },
                            label = { Text(stringResource(R.string.selling_price_rupees)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = firstProdStock,
                            onValueChange = { firstProdStock = it },
                            label = { Text(stringResource(R.string.opening_stock)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (step > 0) {
                        SecondaryButton(
                            text = stringResource(R.string.back),
                            onClick = { step-- },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (step < 4) {
                        PrimaryButton(
                            text = stringResource(R.string.continue_btn),
                            onClick = { step++ },
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        PrimaryButton(
                            text = stringResource(R.string.finish_setup),
                            onClick = { finishOnboarding(addSampleProduct = true) },
                            enabled = !isSaving,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (step == 4) {
                    TextButton(
                        onClick = { finishOnboarding(addSampleProduct = false) },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(stringResource(R.string.skip_for_now))
                    }
                }
            }
        }
    }
}
