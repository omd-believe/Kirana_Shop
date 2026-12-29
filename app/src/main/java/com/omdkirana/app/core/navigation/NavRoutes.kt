package com.omdkirana.app.core.navigation

import androidx.annotation.StringRes
import com.omdkirana.app.R

enum class BottomNavTab(@StringRes val labelRes: Int, val route: String) {
    HOME(R.string.nav_home, "home"),
    BILLS(R.string.nav_bills, "bills"),
    NEW_BILL(R.string.nav_new_bill, "billing"),
    STOCK(R.string.nav_stock, "stock"),
    MORE(R.string.nav_more, "more")
}

object NavRoutes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val BILLS = "bills"
    const val BILLING = "billing"
    const val PAYMENT = "payment"
    const val INVOICE_SUCCESS = "invoice_success/{saleId}"
    const val STOCK = "stock"
    const val MASTER_CATALOG = "master_catalog"
    const val PRODUCT_DETAIL = "product_detail/{productId}"
    const val PRODUCT_FORM = "product_form?productId={productId}&barcode={barcode}"
    const val BARCODE_SCANNER = "barcode_scanner/{source}"
    const val MORE = "more"
    const val CUSTOMERS = "customers"
    const val CUSTOMER_DETAIL = "customer_detail/{customerId}"
    const val SUPPLIERS = "suppliers"
    const val PURCHASES = "purchases"
    const val EXPENSES = "expenses"
    const val REPORTS = "reports"
    const val SETTINGS = "settings"

    fun invoiceSuccess(saleId: String) = "invoice_success/$saleId"
    fun productDetail(productId: String) = "product_detail/$productId"
    fun productForm(productId: String? = null, barcode: String? = null): String {
        val p = productId ?: ""
        val b = barcode ?: ""
        return "product_form?productId=$p&barcode=$b"
    }
    fun barcodeScanner(source: String) = "barcode_scanner/$source"
    fun customerDetail(customerId: String) = "customer_detail/$customerId"
}
