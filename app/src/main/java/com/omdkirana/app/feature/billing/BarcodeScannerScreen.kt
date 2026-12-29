package com.omdkirana.app.feature.billing

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.omdkirana.app.R
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.database.entity.ProductEntity
import com.omdkirana.app.core.ui.components.AppTopBar
import com.omdkirana.app.core.ui.components.PrimaryButton
import com.omdkirana.app.core.ui.components.SecondaryButton
import com.omdkirana.app.core.ui.theme.DeepGreen
import com.omdkirana.app.core.ui.theme.PrimaryGreen
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "BarcodeScanner"

@Composable
fun BarcodeScannerScreen(
    continuousMode: Boolean = false,
    previewProduct: ProductEntity? = null,
    previewCartQuantityMillis: Long = 0L,
    unknownBarcodePrompt: String? = null,
    onAuthorizeAddProduct: () -> Unit = {},
    onAddUnknownBarcode: (String) -> Unit = {},
    onDismissUnknownBarcode: () -> Unit = {},
    onBarcodeDetected: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var retryToken by remember { mutableIntStateOf(0) }
    var manualBarcode by remember { mutableStateOf("") }

    val scanGate = remember(continuousMode) { BarcodeScanGate(continuousMode = continuousMode) }
    val isAnalyzingFrame = remember { AtomicBoolean(false) }
    var lastCode by remember { mutableStateOf("") }
    var scanCount by remember { mutableIntStateOf(0) }
    var torchEnabled by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var isDisposed by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        permissionRequestedOnce = true
    }

    // Re-check camera permission when returning from App Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                if (granted != hasPermission) {
                    hasPermission = granted
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) {
            launcher.launch(Manifest.permission.CAMERA)
        }
    }

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val barcodeScanner = remember {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_EAN_13,
                Barcode.FORMAT_EAN_8,
                Barcode.FORMAT_UPC_A,
                Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_CODE_128,
                Barcode.FORMAT_CODE_39,
                Barcode.FORMAT_QR_CODE
            )
            .build()
        BarcodeScanning.getClient(options)
    }

    DisposableEffect(Unit) {
        onDispose {
            isDisposed = true
            try {
                boundCamera?.cameraControl?.enableTorch(false)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to disable torch on dispose", e)
            }
            try {
                cameraProviderRef?.unbindAll()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to unbind camera on dispose", e)
            }
            cameraExecutor.shutdown()
            barcodeScanner.close()
        }
    }

    fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.scan_barcode),
                onBack = onBack,
                actions = {
                    if (hasPermission && cameraError == null && boundCamera?.cameraInfo?.hasFlashUnit() == true) {
                        IconButton(onClick = {
                            val next = !torchEnabled
                            torchEnabled = next
                            boundCamera?.cameraControl?.enableTorch(next)
                        }) {
                            Icon(
                                imageVector = if (torchEnabled) Icons.Default.FlashlightOn else Icons.Default.FlashlightOff,
                                contentDescription = stringResource(R.string.toggle_flashlight)
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center
        ) {
            if (!hasPermission) {
                ScannerFallbackPanel(
                    message = stringResource(R.string.camera_permission_needed),
                    showSettingsButton = permissionRequestedOnce,
                    primaryActionLabel = stringResource(R.string.grant_camera_permission),
                    onPrimaryAction = { launcher.launch(Manifest.permission.CAMERA) },
                    onOpenSettings = { openAppSettings() },
                    manualBarcode = manualBarcode,
                    onManualBarcodeChange = { manualBarcode = it },
                    onSubmitManual = {
                        val code = manualBarcode.trim()
                        if (code.isNotEmpty()) onBarcodeDetected(code)
                    },
                    onBack = onBack
                )
            } else if (cameraError != null) {
                ScannerFallbackPanel(
                    message = cameraError ?: stringResource(R.string.camera_unavailable),
                    showSettingsButton = true,
                    primaryActionLabel = stringResource(R.string.retry),
                    onPrimaryAction = {
                        cameraError = null
                        retryToken++
                    },
                    onOpenSettings = { openAppSettings() },
                    manualBarcode = manualBarcode,
                    onManualBarcodeChange = { manualBarcode = it },
                    onSubmitManual = {
                        val code = manualBarcode.trim()
                        if (code.isNotEmpty()) onBarcodeDetected(code)
                    },
                    onBack = onBack
                )
            } else {
                androidx.compose.runtime.key(retryToken) {
                    AndroidView(
                        factory = { ctx ->
                            val previewView = PreviewView(ctx)
                            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                            cameraProviderFuture.addListener({
                                if (isDisposed) return@addListener
                                try {
                                    val cameraProvider = cameraProviderFuture.get()
                                    cameraProviderRef = cameraProvider
                                    val preview = Preview.Builder().build().apply {
                                        setSurfaceProvider(previewView.surfaceProvider)
                                    }
                                    val resolutionSelector = ResolutionSelector.Builder()
                                        .setResolutionStrategy(
                                            ResolutionStrategy(
                                                Size(1280, 720),
                                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                            )
                                        )
                                        .build()
                                    val imageAnalysis = ImageAnalysis.Builder()
                                        .setResolutionSelector(resolutionSelector)
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .build()

                                    imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                                        val mediaImage = imageProxy.image
                                        if (mediaImage != null && !isDisposed && isAnalyzingFrame.compareAndSet(false, true)) {
                                            val image = InputImage.fromMediaImage(
                                                mediaImage,
                                                imageProxy.imageInfo.rotationDegrees
                                            )
                                            barcodeScanner.process(image)
                                                .addOnSuccessListener { barcodes ->
                                                    if (isDisposed) return@addOnSuccessListener
                                                    val values = barcodes.mapNotNull { it.rawValue }
                                                    if (continuousMode) {
                                                        val detected = values.firstOrNull()?.trim()
                                                        if (!detected.isNullOrBlank()) {
                                                            mainExecutor.execute {
                                                                if (!isDisposed) {
                                                                    lastCode = detected
                                                                    onBarcodeDetected(detected)
                                                                }
                                                            }
                                                        }
                                                    } else {
                                                        val accepted = scanGate.onFrameResult(values, System.currentTimeMillis())
                                                        if (accepted != null) {
                                                            mainExecutor.execute {
                                                                if (isDisposed) return@execute
                                                                lastCode = accepted
                                                                scanCount++
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                onBarcodeDetected(accepted)
                                                            }
                                                        }
                                                    }
                                                }
                                                .addOnFailureListener { e ->
                                                    Log.w(TAG, "Barcode frame processing failed", e)
                                                }
                                                .addOnCompleteListener {
                                                    isAnalyzingFrame.set(false)
                                                    imageProxy.close()
                                                }
                                        } else {
                                            imageProxy.close()
                                        }
                                    }

                                    cameraProvider.unbindAll()
                                    boundCamera = cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        imageAnalysis
                                    )
                                } catch (e: Exception) {
                                    Log.e(TAG, "Camera initialization failed", e)
                                    mainExecutor.execute {
                                        if (!isDisposed) {
                                            cameraError = e.localizedMessage ?: "Camera unavailable"
                                        }
                                    }
                                }
                            }, mainExecutor)
                            previewView
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (continuousMode) {
                        if (unknownBarcodePrompt != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.unknown_barcode_msg, unknownBarcodePrompt),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SecondaryButton(
                                            text = stringResource(R.string.cancel),
                                            onClick = onDismissUnknownBarcode,
                                            modifier = Modifier.weight(1f)
                                        )
                                        PrimaryButton(
                                            text = stringResource(R.string.add_product),
                                            onClick = { onAddUnknownBarcode(unknownBarcodePrompt) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        } else if (previewProduct != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = previewProduct.name,
                                                style = MaterialTheme.typography.titleLarge
                                            )
                                            Text(
                                                text = "${MoneyUtils.formatPaise(previewProduct.sellingPricePaise)} / ${previewProduct.unit}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (previewCartQuantityMillis > 0L) {
                                            Surface(
                                                color = PrimaryGreen.copy(alpha = 0.15f),
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Text(
                                                    text = "× ${QuantityUtils.formatQuantity(previewCartQuantityMillis)}",
                                                    style = MaterialTheme.typography.headlineMedium,
                                                    color = DeepGreen,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SecondaryButton(
                                            text = stringResource(R.string.done),
                                            onClick = onBack,
                                            modifier = Modifier.weight(1f)
                                        )
                                        PrimaryButton(
                                            text = stringResource(R.string.scan_add_btn),
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onAuthorizeAddProduct()
                                            },
                                            modifier = Modifier.weight(1.6f)
                                        )
                                    }
                                }
                            }
                        } else {
                            Surface(
                                color = Color.Black.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.scanner_hint),
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                            SecondaryButton(
                                text = stringResource(R.string.done),
                                onClick = onBack,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else {
                        Surface(
                            color = Color.Black.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.scanner_hint),
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScannerFallbackPanel(
    message: String,
    showSettingsButton: Boolean,
    primaryActionLabel: String,
    onPrimaryAction: () -> Unit,
    onOpenSettings: () -> Unit,
    manualBarcode: String,
    onManualBarcodeChange: (String) -> Unit,
    onSubmitManual: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(text = message, style = MaterialTheme.typography.bodyLarge)
        PrimaryButton(
            text = primaryActionLabel,
            onClick = onPrimaryAction,
            modifier = Modifier.fillMaxWidth()
        )
        if (showSettingsButton) {
            SecondaryButton(
                text = stringResource(R.string.open_settings),
                onClick = onOpenSettings,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = manualBarcode,
            onValueChange = onManualBarcodeChange,
            label = { Text(stringResource(R.string.enter_barcode_manually)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SecondaryButton(
                text = stringResource(R.string.back),
                onClick = onBack,
                modifier = Modifier.weight(1f)
            )
            PrimaryButton(
                text = stringResource(R.string.continue_btn),
                enabled = manualBarcode.isNotBlank(),
                onClick = onSubmitManual,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
