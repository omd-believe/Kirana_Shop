package com.omdkirana.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.omdkirana.app.core.common.SecurityUtils
import com.omdkirana.app.core.ui.components.PrimaryButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.omdkirana.app.core.database.entity.ProductEntity
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.omdkirana.app.core.common.LocaleHelper
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.database.entity.AppSettingsEntity
import com.omdkirana.app.core.navigation.BottomNavTab
import com.omdkirana.app.core.navigation.NavRoutes
import com.omdkirana.app.core.ui.components.BottomNavigation
import com.omdkirana.app.core.ui.components.LoadingState
import com.omdkirana.app.core.ui.theme.OmdKiranaTheme
import com.omdkirana.app.feature.billing.BarcodeScannerScreen
import com.omdkirana.app.feature.billing.BillingScreen
import com.omdkirana.app.feature.billing.BillingViewModel
import com.omdkirana.app.feature.bills.BillsScreen
import com.omdkirana.app.feature.customers.CustomerDetailScreen
import com.omdkirana.app.feature.customers.CustomersScreen
import com.omdkirana.app.feature.expenses.ExpensesScreen
import com.omdkirana.app.feature.home.HomeScreen
import com.omdkirana.app.feature.inventory.MasterCatalogScreen
import com.omdkirana.app.feature.inventory.ProductDetailScreen
import com.omdkirana.app.feature.inventory.ProductFormScreen
import com.omdkirana.app.feature.inventory.StockScreen
import com.omdkirana.app.feature.invoice.InvoiceSuccessScreen
import com.omdkirana.app.feature.more.MoreScreen
import com.omdkirana.app.feature.onboarding.OnboardingScreen
import com.omdkirana.app.feature.payment.PaymentScreen
import com.omdkirana.app.feature.purchases.PurchasesScreen
import com.omdkirana.app.feature.purchases.SuppliersScreen
import com.omdkirana.app.feature.reports.ReportsScreen
import com.omdkirana.app.feature.settings.SettingsScreen

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as KiranaApplication).container

        setContent {
            val settings by container.shopRepository.observeSettings().collectAsState(initial = null)
            var initialized by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                container.shopRepository.getOrCreateSettings()
                initialized = true
            }

            val langCode = settings?.languageCode ?: "en"
            val localizedContext = remember(langCode) {
                LocaleHelper.applyLanguage(langCode)
                LocaleHelper.wrapContext(this, langCode)
            }

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalActivityResultRegistryOwner provides this@MainActivity
            ) {
                OmdKiranaTheme(darkTheme = settings?.darkThemeEnabled == true) {
                    val s = settings
                    var isUnlocked by remember(s?.appLockEnabled) {
                        mutableStateOf(s?.appLockEnabled != true || s.appPinHash.isBlank())
                    }
                    if (!initialized || s == null) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            LoadingState()
                        }
                    } else if (!isUnlocked) {
                        AppLockGate(
                            storedPinHash = s.appPinHash,
                            onUnlocked = { isUnlocked = true }
                        )
                    } else {
                        KiranaAppRoot(
                            container = container,
                            settings = s
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KiranaAppRoot(
    container: AppContainer,
    settings: AppSettingsEntity
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val billingViewModel: BillingViewModel = viewModel(
        factory = BillingViewModel.Factory(container, context.applicationContext)
    )
    var existingScannedProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var pendingBillingProductReturn by remember { mutableStateOf(false) }
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val startDestination = if (settings.onboardingCompleted && settings.shopId.isNotBlank()) {
        NavRoutes.HOME
    } else {
        NavRoutes.ONBOARDING
    }

    val currentTab = BottomNavTab.entries.find { it.route == currentRoute }
    val showBottomBar = currentTab != null

    val pendingSyncCount by container.businessRepository
        .observePendingSyncCount(settings.shopId)
        .collectAsState(initial = 0)
    val isSyncing by container.syncCoordinator.isSyncing.collectAsState()
    val syncBannerState = container.syncCoordinator.computeBannerState(
        pendingCount = pendingSyncCount,
        isSyncingNow = isSyncing,
        lastBackupAt = settings.lastBackupAt
    )

    Scaffold(
        bottomBar = {
            if (showBottomBar && currentTab != null) {
                BottomNavigation(
                    currentTab = currentTab,
                    onTabSelected = { tab ->
                        if (tab.route != currentRoute) {
                            navController.navigate(tab.route) {
                                popUpTo(NavRoutes.HOME) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    }
                )
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(padding)
        ) {
            composable(NavRoutes.ONBOARDING) {
                OnboardingScreen(
                    container = container,
                    onCompleted = {
                        navController.navigate(NavRoutes.HOME) {
                            popUpTo(NavRoutes.ONBOARDING) { inclusive = true }
                        }
                    }
                )
            }

            composable(NavRoutes.HOME) {
                HomeScreen(
                    container = container,
                    shopId = settings.shopId,
                    syncState = syncBannerState,
                    pendingSyncCount = pendingSyncCount,
                    onNewBill = { navController.navigate(NavRoutes.BILLING) },
                    onScanBarcode = { navController.navigate(NavRoutes.barcodeScanner("billing")) },
                    onAddProduct = { navController.navigate(NavRoutes.productForm()) },
                    onAddCustomer = { navController.navigate(NavRoutes.CUSTOMERS) },
                    onAddPurchase = { navController.navigate(NavRoutes.PURCHASES) },
                    onAddExpense = { navController.navigate(NavRoutes.EXPENSES) },
                    onOpenSale = { saleId -> navController.navigate(NavRoutes.invoiceSuccess(saleId)) },
                    onOpenProduct = { prodId -> navController.navigate(NavRoutes.productDetail(prodId)) },
                    onSyncNow = { container.syncCoordinator.enqueueImmediateSync() }
                )
            }

            composable(NavRoutes.BILLS) {
                BillsScreen(
                    container = container,
                    shopId = settings.shopId,
                    onOpenSale = { saleId -> navController.navigate(NavRoutes.invoiceSuccess(saleId)) }
                )
            }

            composable(NavRoutes.BILLING) {
                BillingScreen(
                    container = container,
                    shopId = settings.shopId,
                    viewModel = billingViewModel,
                    onOpenScanner = { navController.navigate(NavRoutes.barcodeScanner("billing")) },
                    onAddUnknownProduct = { barcode ->
                        pendingBillingProductReturn = true
                        navController.navigate(NavRoutes.productForm(barcode = barcode))
                    },
                    onProceedToPayment = { navController.navigate(NavRoutes.PAYMENT) }
                )
            }

            composable(NavRoutes.PAYMENT) {
                PaymentScreen(
                    container = container,
                    shopId = settings.shopId,
                    userId = settings.currentUserId,
                    deviceId = settings.currentDeviceId,
                    billingViewModel = billingViewModel,
                    onBack = { navController.popBackStack() },
                    onSaleCompleted = { saleId ->
                        navController.navigate(NavRoutes.invoiceSuccess(saleId)) {
                            popUpTo(NavRoutes.BILLING) { inclusive = true }
                        }
                    }
                )
            }

            composable(
                route = NavRoutes.INVOICE_SUCCESS,
                arguments = listOf(navArgument("saleId") { type = NavType.StringType })
            ) { backStack ->
                val saleId = backStack.arguments?.getString("saleId").orEmpty()
                InvoiceSuccessScreen(
                    container = container,
                    saleId = saleId,
                    onRepeatBill = { id ->
                        billingViewModel.loadItemsFromSale(id) {
                            navController.navigate(NavRoutes.BILLING) {
                                popUpTo(NavRoutes.HOME)
                            }
                        }
                    },
                    onNewBill = {
                        navController.navigate(NavRoutes.BILLING) {
                            popUpTo(NavRoutes.HOME)
                        }
                    },
                    onGoHome = {
                        navController.navigate(NavRoutes.HOME) {
                            popUpTo(NavRoutes.HOME) { inclusive = true }
                        }
                    }
                )
            }

            composable(NavRoutes.STOCK) {
                StockScreen(
                    container = container,
                    shopId = settings.shopId,
                    existingScannedProduct = existingScannedProduct,
                    onDismissExistingProduct = { existingScannedProduct = null },
                    onEditExistingProduct = { id -> navController.navigate(NavRoutes.productForm(productId = id)) },
                    onOpenProduct = { prodId -> navController.navigate(NavRoutes.productDetail(prodId)) },
                    onScanToAddProduct = { navController.navigate(NavRoutes.barcodeScanner("stock_add")) },
                    onEnterManually = { navController.navigate(NavRoutes.productForm()) },
                    onOpenScanner = { navController.navigate(NavRoutes.barcodeScanner("stock_add")) },
                    onOpenMasterCatalog = { navController.navigate(NavRoutes.MASTER_CATALOG) }
                )
            }

            composable(NavRoutes.MASTER_CATALOG) {
                MasterCatalogScreen(
                    container = container,
                    shopId = settings.shopId,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                route = NavRoutes.PRODUCT_DETAIL,
                arguments = listOf(navArgument("productId") { type = NavType.StringType })
            ) { backStack ->
                val productId = backStack.arguments?.getString("productId").orEmpty()
                val pendingAlias by backStack.savedStateHandle
                    .getStateFlow<String?>("alias_barcode", null)
                    .collectAsState()
                ProductDetailScreen(
                    container = container,
                    productId = productId,
                    deviceId = settings.currentDeviceId,
                    userId = settings.currentUserId,
                    pendingAliasBarcode = pendingAlias,
                    onConsumePendingAliasBarcode = {
                        backStack.savedStateHandle["alias_barcode"] = null
                    },
                    onScanAliasBarcode = {
                        navController.navigate(NavRoutes.barcodeScanner("add_alias"))
                    },
                    onBack = { navController.popBackStack() },
                    onEditProduct = { id -> navController.navigate(NavRoutes.productForm(productId = id)) }
                )
            }

            composable(
                route = NavRoutes.PRODUCT_FORM,
                arguments = listOf(
                    navArgument("productId") { type = NavType.StringType; defaultValue = "" },
                    navArgument("barcode") { type = NavType.StringType; defaultValue = "" }
                )
            ) { backStack ->
                val productId = backStack.arguments?.getString("productId").orEmpty().ifBlank { null }
                val barcode = backStack.arguments?.getString("barcode").orEmpty().ifBlank { null }
                val scannedFlow by backStack.savedStateHandle.getStateFlow<String?>("scanned_barcode", null).collectAsState()
                ProductFormScreen(
                    container = container,
                    shopId = settings.shopId,
                    deviceId = settings.currentDeviceId,
                    userId = settings.currentUserId,
                    productId = productId,
                    prefilledBarcode = barcode,
                    scannedBarcodeFlow = scannedFlow,
                    onOpenScanner = { navController.navigate(NavRoutes.barcodeScanner("product_form")) },
                    onSaved = { savedId ->
                        if (pendingBillingProductReturn) {
                            pendingBillingProductReturn = false
                            billingViewModel.addProductByIdToCart(savedId)
                        }
                        navController.popBackStack()
                    },
                    onBack = {
                        pendingBillingProductReturn = false
                        navController.popBackStack()
                    }
                )
            }

            composable(
                route = NavRoutes.BARCODE_SCANNER,
                arguments = listOf(navArgument("source") { type = NavType.StringType })
            ) { backStack ->
                val source = backStack.arguments?.getString("source").orEmpty()
                val billingState by billingViewModel.uiState.collectAsState()
                val previewProd = billingState.scannerPreviewProduct
                val previewCartQty = previewProd?.let { prod ->
                    billingState.cartItems.find { it.productId == prod.id }?.quantityMillis ?: 0L
                } ?: 0L
                BarcodeScannerScreen(
                    continuousMode = (source == "billing"),
                    previewProduct = if (source == "billing") previewProd else null,
                    previewCartQuantityMillis = if (source == "billing") previewCartQty else 0L,
                    unknownBarcodePrompt = if (source == "billing") billingState.scannerPreviewUnknownBarcode else null,
                    onAuthorizeAddProduct = { billingViewModel.authorizeAddPreviewedProduct() },
                    onAddUnknownBarcode = { unknownCode ->
                        billingViewModel.clearScannerPreview()
                        pendingBillingProductReturn = true
                        navController.popBackStack()
                        navController.navigate(NavRoutes.productForm(barcode = unknownCode))
                    },
                    onDismissUnknownBarcode = { billingViewModel.clearScannerPreview() },
                    onBarcodeDetected = { code ->
                        when (source) {
                            "billing" -> {
                                billingViewModel.previewBarcodeInScanner(settings.shopId, code)
                            }
                            "product_form" -> {
                                navController.previousBackStackEntry?.savedStateHandle?.set("scanned_barcode", code)
                                navController.popBackStack()
                            }
                            "add_alias" -> {
                                navController.previousBackStackEntry?.savedStateHandle?.set("alias_barcode", code)
                                navController.popBackStack()
                            }
                            else -> {
                                scope.launch {
                                    val existing = container.inventoryRepository.findByBarcodeAnyStatus(settings.shopId, code)
                                    navController.popBackStack()
                                    if (existing != null) {
                                        existingScannedProduct = existing
                                    } else {
                                        navController.navigate(NavRoutes.productForm(barcode = code))
                                    }
                                }
                            }
                        }
                    },
                    onBack = {
                        if (source == "billing") billingViewModel.clearScannerPreview()
                        navController.popBackStack()
                    }
                )
            }

            composable(NavRoutes.MORE) {
                MoreScreen(
                    onOpenCustomers = { navController.navigate(NavRoutes.CUSTOMERS) },
                    onOpenPurchases = { navController.navigate(NavRoutes.PURCHASES) },
                    onOpenSuppliers = { navController.navigate(NavRoutes.SUPPLIERS) },
                    onOpenExpenses = { navController.navigate(NavRoutes.EXPENSES) },
                    onOpenReports = { navController.navigate(NavRoutes.REPORTS) },
                    onOpenSettings = { navController.navigate(NavRoutes.SETTINGS) },
                    onOpenMasterCatalog = { navController.navigate(NavRoutes.MASTER_CATALOG) }
                )
            }

            composable(NavRoutes.CUSTOMERS) {
                CustomersScreen(
                    container = container,
                    shopId = settings.shopId,
                    onOpenCustomer = { custId -> navController.navigate(NavRoutes.customerDetail(custId)) },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                route = NavRoutes.CUSTOMER_DETAIL,
                arguments = listOf(navArgument("customerId") { type = NavType.StringType })
            ) { backStack ->
                val custId = backStack.arguments?.getString("customerId").orEmpty()
                CustomerDetailScreen(
                    container = container,
                    shopId = settings.shopId,
                    customerId = custId,
                    deviceId = settings.currentDeviceId,
                    userId = settings.currentUserId,
                    onBack = { navController.popBackStack() },
                    onCreateCreditSale = { customer ->
                        billingViewModel.selectCustomer(customer)
                        navController.navigate(NavRoutes.BILLING)
                    },
                    onOpenSale = { saleId ->
                        navController.navigate(NavRoutes.invoiceSuccess(saleId))
                    }
                )
            }

            composable(NavRoutes.SUPPLIERS) {
                SuppliersScreen(
                    container = container,
                    shopId = settings.shopId,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(NavRoutes.PURCHASES) {
                PurchasesScreen(
                    container = container,
                    shopId = settings.shopId,
                    deviceId = settings.currentDeviceId,
                    userId = settings.currentUserId,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(NavRoutes.EXPENSES) {
                ExpensesScreen(
                    container = container,
                    shopId = settings.shopId,
                    deviceId = settings.currentDeviceId,
                    userId = settings.currentUserId,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(NavRoutes.REPORTS) {
                ReportsScreen(
                    container = container,
                    shopId = settings.shopId,
                    userId = settings.currentUserId,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(NavRoutes.SETTINGS) {
                SettingsScreen(
                    container = container,
                    shopId = settings.shopId,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}

@Composable
private fun AppLockGate(
    storedPinHash: String,
    onUnlocked: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("OMD Kirana", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text("Enter App PIN to unlock", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = pin,
                onValueChange = {
                    if (it.length <= 6 && it.all { ch -> ch.isDigit() }) {
                        pin = it
                        error = false
                    }
                },
                label = { Text("PIN") },
                isError = error,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (error) {
                Spacer(Modifier.height(6.dp))
                Text("Incorrect PIN", color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(16.dp))
            PrimaryButton(
                text = "Unlock",
                onClick = {
                    if (SecurityUtils.verifyPin(pin, storedPinHash)) {
                        onUnlocked()
                    } else {
                        error = true
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
