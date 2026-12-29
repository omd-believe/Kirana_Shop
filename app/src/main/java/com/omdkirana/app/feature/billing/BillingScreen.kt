package com.omdkirana.app.feature.billing

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Discount
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.omdkirana.app.R
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.ProductUnits
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.domain.CartItem
import com.omdkirana.app.core.voice.AudioRecorderHelper
import com.omdkirana.app.core.voice.SpeechEngineResult
import com.omdkirana.app.core.voice.SpeechEngineState
import com.omdkirana.app.core.ui.components.BarcodeScanButton
import java.io.File
import com.omdkirana.app.core.ui.components.EmptyState
import com.omdkirana.app.core.ui.components.MoneyText
import com.omdkirana.app.core.ui.components.PrimaryButton
import com.omdkirana.app.core.ui.components.ProductCard
import com.omdkirana.app.core.ui.components.QuantitySelector
import com.omdkirana.app.core.ui.components.SearchBar
import com.omdkirana.app.core.ui.theme.AmberAccent
import com.omdkirana.app.core.ui.theme.DeepGreen
import com.omdkirana.app.core.ui.theme.PrimaryGreen
import com.omdkirana.app.core.ui.theme.SoftGreen

@Composable
fun BillingScreen(
    container: AppContainer,
    shopId: String,
    viewModel: BillingViewModel,
    onOpenScanner: () -> Unit,
    onAddUnknownProduct: (String) -> Unit,
    onProceedToPayment: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val products by remember(shopId, state.searchQuery) {
        container.inventoryRepository.searchProducts(shopId, state.searchQuery)
    }.collectAsState(initial = emptyList())

    var editingQtyItem by remember { mutableStateOf<CartItem?>(null) }
    var editingPriceItem by remember { mutableStateOf<CartItem?>(null) }
    var showDiscountDialog by remember { mutableStateOf(false) }
    var showCustomerDialog by remember { mutableStateOf(false) }
    var showQuickAddCustomer by remember { mutableStateOf(false) }
    var showClearCartConfirm by remember { mutableStateOf(false) }
    var showHeldBillsDialog by remember { mutableStateOf(false) }
    var linkBarcodeTargetCode by remember { mutableStateOf<String?>(null) }
    var isVoiceListening by remember { mutableStateOf(false) }
    var voicePartialText by remember { mutableStateOf<String?>(null) }
    var voiceErrorText by remember { mutableStateOf<String?>(null) }
    var speechLangTag by remember { mutableStateOf("hi-IN") }
    var speechEngineState by remember { mutableStateOf(SpeechEngineState.READY) }
    var lastAudioClipFile by remember { mutableStateOf<File?>(null) }
    var showEditTranscriptDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val heldBills by remember(shopId) {
        container.salesRepository.observeHeldBills(shopId)
    }.collectAsState(initial = emptyList())

    val systemSpeechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isVoiceListening = false
        speechEngineState = SpeechEngineState.READY
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotEmpty()) {
                voiceErrorText = null
                viewModel.processVoiceTranscript(shopId, spoken)
            }
        }
    }

    val androidFallbackEngine = remember(shopId) {
        object : com.omdkirana.app.core.voice.SpeechEngine {
            override val engineId = "android_speech_fallback"
            override val isOfflineCapable = false
            private var helper: AndroidSpeechHelper? = null
            override fun isAvailable() = android.speech.SpeechRecognizer.isRecognitionAvailable(context)
            override fun startListening(
                languageTag: String,
                onState: (SpeechEngineState) -> Unit,
                onResult: (SpeechEngineResult) -> Unit
            ) {
                helper?.stopListening()
                helper = AndroidSpeechHelper(
                    context = context,
                    onListeningChanged = { onState(if (it) SpeechEngineState.LISTENING else SpeechEngineState.READY) },
                    onPartialResult = { onResult(SpeechEngineResult.Partial(it)) },
                    onFinalResult = {
                        onState(SpeechEngineState.READY)
                        onResult(SpeechEngineResult.Final(it, 0.80f, engineId))
                    },
                    onError = {
                        onState(SpeechEngineState.ERROR)
                        onResult(SpeechEngineResult.Error(it))
                    },
                    onLaunchSystemSpeechIntent = { intent ->
                        runCatching { systemSpeechLauncher.launch(intent) }
                            .onFailure {
                                onState(SpeechEngineState.ERROR)
                                onResult(SpeechEngineResult.Error("Speech recognition unavailable on this device. Use search or barcode."))
                            }
                    }
                ).also { it.startListening(languageTag, preferOffline = true) }
            }
            override fun stopListening() { helper?.stopListening() }
            override fun release() { helper?.stopListening() }
        }
    }

    val audioRecorder = remember(shopId) { AudioRecorderHelper(context) }

    val speechEngine = remember(shopId) {
        // ₹0-cost offline-first Android SpeechRecognizer (with Error 13 fallback)
        androidFallbackEngine
    }

    DisposableEffect(speechEngine, audioRecorder) {
        onDispose {
            speechEngine.release()
            audioRecorder.release()
        }
    }

    val startVoiceCapture: () -> Unit = {
        lastAudioClipFile = audioRecorder.startRecording()
        speechEngine.startListening(
            languageTag = speechLangTag,
            onState = { st ->
                speechEngineState = st
                isVoiceListening = st == SpeechEngineState.LISTENING
                if (st != SpeechEngineState.LISTENING) {
                    lastAudioClipFile = audioRecorder.stopRecording()
                }
            },
            onResult = { res ->
                lastAudioClipFile = audioRecorder.stopRecording()
                when (res) {
                    is SpeechEngineResult.Partial -> voicePartialText = res.transcript
                    is SpeechEngineResult.Final -> {
                        voicePartialText = null
                        voiceErrorText = null
                        viewModel.processVoiceTranscript(shopId, res.transcript)
                    }
                    is SpeechEngineResult.Error -> {
                        voicePartialText = null
                        voiceErrorText = res.message
                    }
                }
            }
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voiceErrorText = null
            startVoiceCapture()
        } else {
            voiceErrorText = "Microphone permission denied. Use search or barcode scanning."
        }
    }

    val customers by remember(shopId, showCustomerDialog) {
        if (showCustomerDialog) container.customerRepository.observeCustomers(shopId)
        else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    Column(modifier = Modifier.fillMaxSize()) {
        // TOP: Search + Barcode Scanner
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.nav_new_bill),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (state.canUndo) {
                            IconButton(onClick = viewModel::undoLastAction) {
                                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                            }
                        }
                        if (state.cartItems.isNotEmpty() || heldBills.isNotEmpty()) {
                            TextButton(onClick = {
                                if (state.cartItems.isNotEmpty() && heldBills.isEmpty()) {
                                    viewModel.holdCurrentBill(shopId)
                                } else {
                                    showHeldBillsDialog = true
                                }
                            }) {
                                Icon(Icons.Default.PauseCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (heldBills.isNotEmpty()) "Held (${heldBills.size})" else "Hold")
                            }
                        }
                        if (state.cartItems.isNotEmpty()) {
                            IconButton(onClick = { showClearCartConfirm = true }) {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = stringResource(R.string.clear_cart),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        TextButton(onClick = { showCustomerDialog = true }) {
                            Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = state.selectedCustomer?.name ?: stringResource(R.string.customer_optional),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                // Voice-first Hero Speak to Bill bar + Language toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = when {
                            isVoiceListening -> MaterialTheme.colorScheme.errorContainer
                            speechEngineState == SpeechEngineState.PROCESSING -> AmberAccent.copy(alpha = 0.25f)
                            else -> DeepGreen
                        },
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                if (isVoiceListening) {
                                    speechEngine.stopListening()
                                } else {
                                    val hasPerm = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasPerm) {
                                        voiceErrorText = null
                                        startVoiceCapture()
                                    } else {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (isVoiceListening) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = if (isVoiceListening) "Stop listening" else "Speak to Bill",
                                tint = if (isVoiceListening) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.White
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    isVoiceListening -> "Tap to Finish Speaking"
                                    speechEngineState == SpeechEngineState.PROCESSING -> "Processing Voice…"
                                    else -> "Speak to Bill"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isVoiceListening) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.White
                            )
                        }
                    }
                    TextButton(onClick = {
                        speechLangTag = when (speechLangTag) {
                            "hi-IN" -> "mr-IN"
                            "mr-IN" -> "en-IN"
                            else -> "hi-IN"
                        }
                    }) {
                        Text(
                            text = speechLangTag.substringBefore("-").uppercase(),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SearchBar(
                        query = state.searchQuery,
                        onQueryChange = viewModel::updateSearchQuery,
                        placeholder = stringResource(R.string.search_products_hint),
                        modifier = Modifier.weight(1f)
                    )
                    BarcodeScanButton(onClick = onOpenScanner)
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // Voice listening / draft / replay / fallback banner
        if (isVoiceListening || speechEngineState == SpeechEngineState.PROCESSING || voicePartialText != null || voiceErrorText != null || state.voiceStatusMessage != null || state.lastTranscript != null) {
            Surface(
                color = if (voiceErrorText != null) MaterialTheme.colorScheme.errorContainer else SoftGreen,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val bannerText = when {
                            isVoiceListening -> "Listening (${speechLangTag.substringBefore("-").uppercase()})… ${voicePartialText.orEmpty()}"
                            speechEngineState == SpeechEngineState.PROCESSING -> "Processing voice…"
                            voiceErrorText != null -> voiceErrorText!!
                            !state.lastTranscript.isNullOrBlank() && !state.voiceStatusMessage.isNullOrBlank() ->
                                "\"${state.lastTranscript}\" → ${state.voiceStatusMessage}"
                            else -> state.voiceStatusMessage.orEmpty()
                        }
                        Text(
                            text = bannerText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (voiceErrorText != null) MaterialTheme.colorScheme.onErrorContainer else DeepGreen,
                            modifier = Modifier.weight(1f)
                        )
                        if (!isVoiceListening && speechEngineState != SpeechEngineState.PROCESSING) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                lastAudioClipFile?.takeIf { it.exists() }?.let { clip ->
                                    IconButton(
                                        onClick = { AudioRecorderHelper.replay(clip) { voiceErrorText = it } },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = "Replay last audio", tint = DeepGreen)
                                    }
                                }
                                if (!state.lastTranscript.isNullOrBlank()) {
                                    IconButton(
                                        onClick = { showEditTranscriptDialog = true },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = "Edit transcript", tint = DeepGreen)
                                    }
                                }
                                if (state.voiceUnknownQuery != null) {
                                    TextButton(onClick = {
                                        voiceErrorText = null
                                        viewModel.dismissVoicePrompts()
                                        startVoiceCapture()
                                    }) {
                                        Text("Retry")
                                    }
                                }
                                TextButton(onClick = {
                                    voiceErrorText = null
                                    state.voiceUnknownQuery?.let { q -> viewModel.updateSearchQuery(q) }
                                    viewModel.dismissVoicePrompts()
                                }) {
                                    Text(if (state.voiceUnknownQuery != null) "Search" else stringResource(R.string.ok))
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showEditTranscriptDialog) {
            var editedTranscript by remember(state.lastTranscript) { mutableStateOf(state.lastTranscript.orEmpty()) }
            AlertDialog(
                onDismissRequest = { showEditTranscriptDialog = false },
                title = { Text("Edit Voice Transcript") },
                text = {
                    OutlinedTextField(
                        value = editedTranscript,
                        onValueChange = { editedTranscript = it },
                        label = { Text("Transcript") },
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        showEditTranscriptDialog = false
                        if (editedTranscript.isNotBlank()) {
                            viewModel.processVoiceTranscript(shopId, editedTranscript)
                        }
                    }) { Text("Apply") }
                },
                dismissButton = {
                    TextButton(onClick = { showEditTranscriptDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }

        // 1-Tap Horizontal Picker Strip for Brand / Variant Disambiguation (non-blocking)
        state.voicePendingDisambiguation?.let { pending ->
            Surface(
                color = AmberAccent.copy(alpha = 0.16f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Which ${pending.query} item?",
                            style = MaterialTheme.typography.titleSmall,
                            color = DeepGreen,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(onClick = viewModel::dismissVoicePrompts) {
                            Text("Skip ×", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(pending.candidates, key = { "p_${it.id}" }) { candidate ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, PrimaryGreen),
                                modifier = Modifier
                                    .clickable { viewModel.resolveVoiceDisambiguation(shopId, candidate) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(candidate.name, style = MaterialTheme.typography.labelLarge)
                                    MoneyText(
                                        paise = candidate.sellingPricePaise,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = DeepGreen
                                    )
                                }
                            }
                        }
                        items(pending.masterCandidates, key = { "mc_${it.id}" }) { mc ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, PrimaryGreen),
                                modifier = Modifier
                                    .clickable { viewModel.resolveMasterDisambiguation(mc) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(mc.canonicalName, style = MaterialTheme.typography.labelLarge)
                                    MoneyText(
                                        paise = mc.defaultPricePaise,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = DeepGreen
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Ambiguous spoken price dialog (per-unit vs total)
        state.voicePendingAmbiguousPrice?.let { priceReq ->
            val rupeeStr = MoneyUtils.formatPaise(priceReq.spokenAmountPaise)
            val qtyStr = QuantityUtils.formatQuantity(priceReq.quantityMillis, priceReq.product.unit)
            AlertDialog(
                onDismissRequest = viewModel::dismissVoicePrompts,
                title = { Text("Clarify Price") },
                text = {
                    Text(
                        "You said $rupeeStr for $qtyStr ${priceReq.product.name}. Did you mean $rupeeStr per ${priceReq.product.unit} or $rupeeStr total?",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.resolveAmbiguousPrice(isPerUnit = true) }) {
                        Text("$rupeeStr / ${priceReq.product.unit}")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.resolveAmbiguousPrice(isPerUnit = false) }) {
                        Text("$rupeeStr Total")
                    }
                }
            )
        }

        // Held bills dialog (Hold current / Resume saved)
        if (showHeldBillsDialog) {
            AlertDialog(
                onDismissRequest = { showHeldBillsDialog = false },
                title = { Text("Held Bills (${heldBills.size})") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.cartItems.isNotEmpty()) {
                            TextButton(onClick = {
                                viewModel.holdCurrentBill(shopId)
                                showHeldBillsDialog = false
                            }) {
                                Text("+ Hold Current Cart")
                            }
                        }
                        if (heldBills.isEmpty()) {
                            Text("No held bills.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            heldBills.forEach { hb ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            viewModel.resumeHeldBill(hb)
                                            showHeldBillsDialog = false
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(hb.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                        Text("Resume", color = PrimaryGreen, style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showHeldBillsDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }

        // Scan confirmation banner
        val scanConfirm = state.lastScanConfirmation
        if (scanConfirm != null) {
            Surface(
                color = SoftGreen,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "✓ $scanConfirm",
                        style = MaterialTheme.typography.labelLarge,
                        color = DeepGreen,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = viewModel::clearScanConfirmation) {
                        Text(stringResource(R.string.ok), color = DeepGreen)
                    }
                }
            }
        }

        // Unknown barcode banner
        val unknownCode = state.unknownScannedBarcode
        if (unknownCode != null) {
            Surface(
                color = AmberAccent.copy(alpha = 0.2f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(
                        text = stringResource(R.string.unknown_barcode_msg, unknownCode),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            viewModel.clearUnknownBarcode()
                            onAddUnknownProduct(unknownCode)
                        }) {
                            Text(stringResource(R.string.add_product), color = DeepGreen, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = {
                            linkBarcodeTargetCode = unknownCode
                        }) {
                            Text(stringResource(R.string.link_to_existing), color = PrimaryGreen, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = viewModel::clearUnknownBarcode) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                }
            }
        }

        // MIDDLE: Search results when typing, OR Cart items + quick pick
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.searchQuery.isNotBlank()) {
                items(products, key = { "search_${it.id}" }) { product ->
                    ProductCard(
                        product = product,
                        onClick = { viewModel.addProductToCart(product) }
                    )
                }
            } else {
                if (state.cartItems.isEmpty()) {
                    item {
                        EmptyState(
                            icon = Icons.Default.AddShoppingCart,
                            title = stringResource(R.string.cart_empty_title),
                            subtitle = stringResource(R.string.cart_empty_subtitle)
                        )
                    }
                    if (products.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.quick_add_products),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        items(products.take(10), key = { "quick_${it.id}" }) { product ->
                            ProductCard(
                                product = product,
                                onClick = { viewModel.addProductToCart(product) }
                            )
                        }
                    }
                } else {
                    items(state.cartItems, key = { it.productId }) { item ->
                        CartItemRow(
                            item = item,
                            onDecrement = {
                                val step = if (ProductUnits.isFractionalUnit(item.unit)) 500L else 1000L
                                viewModel.updateItemQuantity(item.productId, item.quantityMillis - step)
                            },
                            onIncrement = {
                                val step = if (ProductUnits.isFractionalUnit(item.unit)) 500L else 1000L
                                viewModel.updateItemQuantity(item.productId, item.quantityMillis + step)
                            },
                            onEditQuantity = { editingQtyItem = item },
                            onEditPrice = { editingPriceItem = item },
                            onRemove = { viewModel.removeItem(item.productId) },
                            onSaveWalkInToCatalog = { viewModel.saveWalkInItemToCatalog(shopId, item) },
                            onAddToPurchaseList = { viewModel.addCartItemToPurchaseList(shopId, item) }
                        )
                    }
                    if (products.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.quick_add_products),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 12.dp)
                            )
                        }
                        items(products.take(15), key = { "more_${it.id}" }) { product ->
                            ProductCard(
                                product = product,
                                onClick = { viewModel.addProductToCart(product) }
                            )
                        }
                    }
                }
            }
        }

        // BOTTOM: Totals & Checkout
        if (state.cartItems.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.subtotal), style = MaterialTheme.typography.bodyMedium)
                        MoneyText(paise = state.subtotalPaise, style = MaterialTheme.typography.bodyLarge)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDiscountDialog = true }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Discount, contentDescription = null, modifier = Modifier.size(16.dp), tint = PrimaryGreen)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.discount), style = MaterialTheme.typography.bodyMedium, color = PrimaryGreen)
                        }
                        Text(
                            text = if (state.effectiveDiscountPaise > 0) "-${MoneyUtils.formatPaise(state.effectiveDiscountPaise)}" else "Add",
                            style = MaterialTheme.typography.labelLarge,
                            color = PrimaryGreen
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    if (state.hasUnpricedCustomItems) {
                        Text(
                            text = "Enter ₹ price for walk-in item(s) before checkout",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(stringResource(R.string.total), style = MaterialTheme.typography.labelMedium)
                            MoneyText(
                                paise = state.grandTotalPaise,
                                style = MaterialTheme.typography.headlineMedium,
                                color = DeepGreen
                            )
                        }
                        PrimaryButton(
                            text = stringResource(R.string.checkout_btn),
                            enabled = !state.hasUnpricedCustomItems,
                            onClick = onProceedToPayment
                        )
                    }
                }
            }
        }
    }

    // Quantity & Item Discount Editor Dialog (supports fractional 0.5 kg, 1.25 kg etc.)
    editingQtyItem?.let { item ->
        var qtyText by remember(item.productId) {
            mutableStateOf(QuantityUtils.millisToInputString(item.quantityMillis))
        }
        var itemDiscountText by remember(item.productId) {
            mutableStateOf(
                if (item.discountPaise > 0L) MoneyUtils.paiseToInputString(item.discountPaise) else ""
            )
        }
        AlertDialog(
            onDismissRequest = { editingQtyItem = null },
            title = { Text("${item.name} (${item.unit})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text(stringResource(R.string.enter_quantity)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    if (ProductUnits.isFractionalUnit(item.unit)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("0.25", "0.5", "1", "1.25", "2").forEach { preset ->
                                Surface(
                                    onClick = { qtyText = preset },
                                    shape = RoundedCornerShape(8.dp),
                                    color = SoftGreen
                                ) {
                                    Text(
                                        text = preset,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = itemDiscountText,
                        onValueChange = { itemDiscountText = it },
                        label = { Text(stringResource(R.string.discount_amount_rupees)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val millis = QuantityUtils.parseQuantityToMillis(qtyText)
                    val disc = MoneyUtils.parseRupeesToPaise(itemDiscountText) ?: 0L
                    if (millis != null) {
                        viewModel.updateItemQuantityAndDiscount(item.productId, millis, disc)
                    }
                    editingQtyItem = null
                }) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingQtyItem = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Discount Dialog
    if (showDiscountDialog) {
        var discountText by remember {
            mutableStateOf(
                if (state.discountPaise > 0) MoneyUtils.paiseToInputString(state.discountPaise) else ""
            )
        }
        AlertDialog(
            onDismissRequest = { showDiscountDialog = false },
            title = { Text(stringResource(R.string.discount)) },
            text = {
                OutlinedTextField(
                    value = discountText,
                    onValueChange = { discountText = it },
                    label = { Text(stringResource(R.string.discount_amount_rupees)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val paise = MoneyUtils.parseRupeesToPaise(discountText) ?: 0L
                    viewModel.setDiscountPaise(paise)
                    showDiscountDialog = false
                }) {
                    Text(stringResource(R.string.apply))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscountDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Customer Picker Dialog
    if (showCustomerDialog) {
        AlertDialog(
            onDismissRequest = { showCustomerDialog = false },
            title = { Text(stringResource(R.string.select_customer)) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        TextButton(onClick = {
                            viewModel.selectCustomer(null)
                            showCustomerDialog = false
                        }) {
                            Text(stringResource(R.string.walk_in_customer))
                        }
                    }
                    items(customers, key = { it.id }) { cust ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.selectCustomer(cust)
                                    showCustomerDialog = false
                                },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(cust.name, style = MaterialTheme.typography.bodyLarge)
                                MoneyText(paise = cust.outstandingPaise)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showCustomerDialog = false
                    showQuickAddCustomer = true
                }) {
                    Text(stringResource(R.string.add_customer))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomerDialog = false }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    linkBarcodeTargetCode?.let { codeToLink ->
        var linkSearch by remember { mutableStateOf("") }
        var confirmTargetProduct by remember { mutableStateOf<com.omdkirana.app.core.database.entity.ProductEntity?>(null) }
        val matchingProds by remember(shopId, linkSearch) {
            container.inventoryRepository.searchProducts(shopId, linkSearch)
        }.collectAsState(initial = emptyList())

        AlertDialog(
            onDismissRequest = { linkBarcodeTargetCode = null },
            title = { Text(stringResource(R.string.link_barcode_title, codeToLink)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SearchBar(
                        query = linkSearch,
                        onQueryChange = { linkSearch = it },
                        placeholder = stringResource(R.string.search_products_hint)
                    )
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(matchingProds, key = { "link_${it.id}" }) { prod ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { confirmTargetProduct = prod },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(prod.name, style = MaterialTheme.typography.bodyLarge)
                                        val variantInfo = listOfNotNull(
                                            prod.variantLabel.takeIf { it.isNotBlank() },
                                            prod.unit
                                        ).joinToString(" • ")
                                        Text(variantInfo, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    MoneyText(paise = prod.sellingPricePaise)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { linkBarcodeTargetCode = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )

        confirmTargetProduct?.let { target ->
            AlertDialog(
                onDismissRequest = { confirmTargetProduct = null },
                title = { Text(stringResource(R.string.confirm_add_barcode_title)) },
                text = { Text(stringResource(R.string.confirm_add_barcode_message, codeToLink, target.name)) },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                container.inventoryRepository.addBarcodeAlias(shopId, target.id, codeToLink)
                                viewModel.addProductToCart(target)
                            } catch (_: Exception) {
                            }
                            confirmTargetProduct = null
                            linkBarcodeTargetCode = null
                        }
                    }) { Text(stringResource(R.string.save)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmTargetProduct = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }
    }

    editingPriceItem?.let { item ->
        var priceText by remember(item.productId) {
            mutableStateOf(
                if (item.unitPricePaise > 0L) MoneyUtils.paiseToInputString(item.unitPricePaise) else ""
            )
        }
        AlertDialog(
            onDismissRequest = { editingPriceItem = null },
            title = { Text("Set Rate — ${item.name}") },
            text = {
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it },
                    label = { Text("Rate per ${item.unit} (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val paise = MoneyUtils.parseRupeesToPaise(priceText)
                    if (paise != null && paise > 0L) {
                        viewModel.updateItemUnitPrice(item.productId, paise)
                        editingPriceItem = null
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { editingPriceItem = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showClearCartConfirm) {
        com.omdkirana.app.core.ui.components.ConfirmationDialog(
            title = stringResource(R.string.clear_cart),
            message = stringResource(R.string.clear_cart_message),
            confirmText = stringResource(R.string.clear_cart),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                showClearCartConfirm = false
                viewModel.clearCart()
            },
            onDismiss = { showClearCartConfirm = false }
        )
    }

    if (showQuickAddCustomer) {
        var cName by remember { mutableStateOf("") }
        var cPhone by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showQuickAddCustomer = false },
            title = { Text(stringResource(R.string.add_customer)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = cName,
                        onValueChange = { cName = it },
                        label = { Text(stringResource(R.string.customer_name)) },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = cPhone,
                        onValueChange = { cPhone = it },
                        label = { Text(stringResource(R.string.phone_number)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = cName.isNotBlank(),
                    onClick = {
                        scope.launch {
                            val created = container.customerRepository.saveCustomer(
                                shopId = shopId,
                                name = cName,
                                phone = cPhone,
                                address = ""
                            )
                            viewModel.selectCustomer(created)
                            showQuickAddCustomer = false
                        }
                    }
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showQuickAddCustomer = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun CartItemRow(
    item: CartItem,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onEditQuantity: () -> Unit,
    onEditPrice: () -> Unit = {},
    onRemove: () -> Unit,
    onSaveWalkInToCatalog: () -> Unit = {},
    onAddToPurchaseList: () -> Unit = {}
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val tagLabel = when {
                        item.masterCatalogId != null -> " • Catalogue"
                        item.isCustomWalkIn -> " • Walk-in"
                        else -> ""
                    }
                    Text(
                        text = if (item.isCustomWalkIn && item.unitPricePaise <= 0L) {
                            "Enter ₹ / ${item.unit}$tagLabel"
                        } else {
                            "${MoneyUtils.formatPaise(item.unitPricePaise)} / ${item.unit}" +
                                (if (item.effectiveDiscountPaise > 0L) " • -${MoneyUtils.formatPaise(item.effectiveDiscountPaise)}" else "") +
                                tagLabel
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (item.isCustomWalkIn && item.unitPricePaise <= 0L) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.clickable { onEditPrice() }
                    )
                    if (item.isCustomWalkIn) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (item.unitPricePaise <= 0L) {
                                TextButton(
                                    onClick = onEditPrice,
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                ) {
                                    Text("Enter ₹", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            TextButton(
                                onClick = onSaveWalkInToCatalog,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                            ) {
                                Text("+ Stock", style = MaterialTheme.typography.labelSmall, color = PrimaryGreen)
                            }
                            TextButton(
                                onClick = onAddToPurchaseList,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                            ) {
                                Text("+ Buy List", style = MaterialTheme.typography.labelSmall, color = DeepGreen)
                            }
                        }
                    }
                }
                IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuantitySelector(
                    quantityMillis = item.quantityMillis,
                    unit = item.unit,
                    onDecrement = onDecrement,
                    onIncrement = onIncrement,
                    onEditClick = onEditQuantity
                )
                MoneyText(
                    paise = item.lineTotalPaise,
                    style = MaterialTheme.typography.titleLarge,
                    color = DeepGreen
                )
            }
        }
    }
}
