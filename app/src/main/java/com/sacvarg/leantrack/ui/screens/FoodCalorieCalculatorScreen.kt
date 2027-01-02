@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.sacvarg.leantrack.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.FoodCategory
import com.sacvarg.leantrack.core.model.FoodOrigin
import com.sacvarg.leantrack.core.model.MealType
import com.sacvarg.leantrack.core.model.ServingSize
import com.sacvarg.leantrack.data.db.DiscoveryRequestEntity
import com.sacvarg.leantrack.data.db.DiscoveryStatus
import com.sacvarg.leantrack.data.repository.EnqueueOutcome
import com.sacvarg.leantrack.scanner.CalorieProduct
import com.sacvarg.leantrack.scanner.ConsumptionAmount
import com.sacvarg.leantrack.scanner.ConsumptionSummary
import com.sacvarg.leantrack.scanner.EnergySource
import com.sacvarg.leantrack.scanner.FoodCalculator
import com.sacvarg.leantrack.scanner.LabelBasis
import com.sacvarg.leantrack.scanner.NutrientValues
import com.sacvarg.leantrack.search.FoodMatch
import com.sacvarg.leantrack.ui.AppViewModel
import com.sacvarg.leantrack.ui.components.ChipGroup
import com.sacvarg.leantrack.ui.components.InfoBanner
import com.sacvarg.leantrack.ui.components.NumberField
import com.sacvarg.leantrack.ui.components.Pill
import com.sacvarg.leantrack.ui.components.PrimaryButton
import com.sacvarg.leantrack.ui.components.SecondaryButton
import com.sacvarg.leantrack.ui.components.SectionCard
import com.sacvarg.leantrack.ui.components.SelectChip
import com.sacvarg.leantrack.ui.components.StatTile
import com.sacvarg.leantrack.ui.components.TextInputField
import com.sacvarg.leantrack.ui.util.Format
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.roundToInt

private const val STEP_CHOOSE = "choose"
private const val STEP_SEARCH = "search"
private const val STEP_MANUAL = "manual"
private const val STEP_RESULT = "result"
private const val STEP_EDIT = "edit"

@Composable
fun FoodCalorieCalculatorScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onOpenScan: () -> Unit,
    onOpenDiary: () -> Unit,
) {
    val session = vm.container.scanSession
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var method by rememberSaveable { mutableStateOf(STEP_CHOOSE) }
    var product by remember { mutableStateOf<CalorieProduct?>(null) }
    var thumbnail by remember { mutableStateOf<Bitmap?>(null) }
    // Reuse one custom-food row while logging repeated portions of the same calculated product.
    val logFoodId = remember(product) { "custom:calculator:${System.currentTimeMillis()}" }

    // Consume the scan result when the calculator becomes visible again after the scan screen.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (session.calculatorManual) {
            session.clearCalculator()
            product = null
            thumbnail = null
            method = STEP_MANUAL
        }
        val label = session.calculatorLabel
        if (label != null) {
            val bmp = session.calculatorBitmap
            session.clearCalculator()
            product = FoodCalculator.fromParsedLabel(label)
            thumbnail = bmp
            method = STEP_RESULT
        }
    }

    // ----- Search state -----------------------------------------------------
    var query by rememberSaveable { mutableStateOf("") }
    var debouncedQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<FoodMatch>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var discoverMessage by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableStateOf(0) }
    val recents by remember { vm.container.foodRepository.observeRecentlyUsed(8) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val latestRequest: DiscoveryRequestEntity? by remember(debouncedQuery) {
        vm.container.discoveryRepository.observeLatest(debouncedQuery)
    }.collectAsStateWithLifecycle(initialValue = null)

    LaunchedEffect(query) {
        delay(150)
        debouncedQuery = query.trim()
    }
    LaunchedEffect(debouncedQuery, refreshTick, latestRequest?.status, latestRequest?.updatedAt) {
        if (debouncedQuery.isBlank()) {
            searchResults = emptyList()
            searching = false
        } else {
            searching = true
            searchResults = vm.container.foodRepository.search(debouncedQuery, limit = 25).results
            searching = false
        }
    }
    LaunchedEffect(latestRequest?.status, latestRequest?.updatedAt) {
        if (latestRequest?.status == DiscoveryStatus.COMPLETED) {
            vm.container.foodRepository.refresh()
            refreshTick++
        }
    }

    // ----- Result / consumption state --------------------------------------
    var preset by remember(product) {
        mutableStateOf(
            when {
                product == null -> "Whole pack"
                FoodCalculator.packageCaloriesKcal(product!!) != null -> "Whole pack"
                FoodCalculator.servingCaloriesKcal(product!!) != null -> "1 serving"
                else -> "Custom"
            }
        )
    }
    var customMode by remember(product) { mutableStateOf("Grams / ml") }
    var customAmount by remember(product) { mutableStateOf("") }
    var customServings by remember(product) { mutableStateOf("") }
    var mealName by remember { mutableStateOf(MealType.suggestedForHour(LocalTime.now().hour).name) }
    var packageWeightInput by remember(product) { mutableStateOf("") }
    var servingWeightInput by remember(product) { mutableStateOf("") }
    var showOriginal by remember(product) { mutableStateOf(false) }
    var showLogConfirm by remember(product) { mutableStateOf(false) }
    var logging by remember { mutableStateOf(false) }
    var logMessage by remember(product) { mutableStateOf<String?>(null) }
    var logError by remember(product) { mutableStateOf<String?>(null) }

    fun goBack() {
        when (method) {
            STEP_EDIT -> method = STEP_RESULT
            STEP_RESULT -> {
                product = null
                thumbnail = null
                method = STEP_CHOOSE
            }
            else -> {
                if (method == STEP_CHOOSE) onBack() else method = STEP_CHOOSE
            }
        }
    }

    BackHandler(enabled = method != STEP_CHOOSE || product != null) { goBack() }

    val title = when (method) {
        STEP_SEARCH -> "Search foods"
        STEP_MANUAL -> "Enter nutrition"
        STEP_RESULT -> "Calorie results"
        STEP_EDIT -> "Edit values"
        else -> "Food Calorie Calculator"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = { goBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (method) {
                STEP_CHOOSE -> {
                    item {
                        SectionCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Outlined.Calculate,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text("Know exactly what's in it", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        "Whole pack, per serving and your portion — with live updates.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "Scan a nutrition label, search the offline food database, or enter values by hand. Nothing is logged to your diary unless you choose a portion and confirm it.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    item {
                        MethodCard(
                            icon = Icons.Outlined.CameraAlt,
                            title = "Scan nutrition label",
                            subtitle = "Camera or photo upload · crop, rotate, retake · on-device OCR. Reads per 100 g/ml or per serving labels, kJ and kcal.",
                            onClick = {
                                session.clearCalculator()
                                onOpenScan()
                            },
                        )
                    }
                    item {
                        MethodCard(
                            icon = Icons.Outlined.Search,
                            title = "Search food database",
                            subtitle = "Search 2,500+ offline foods first, then optionally use online discovery if you switch it on.",
                            onClick = { method = STEP_SEARCH },
                        )
                    }
                    item {
                        MethodCard(
                            icon = Icons.Outlined.Edit,
                            title = "Enter manually",
                            subtitle = "Calories per 100 g/ml or per serving, macros, serving size and pack weight. kJ is supported too.",
                            onClick = {
                                product = null
                                thumbnail = null
                                method = STEP_MANUAL
                            },
                        )
                    }
                    item {
                        SectionCard(title = "What you'll see") {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("• Entire product — package weight × per-100 values (or the declared per-pack energy).", style = MaterialTheme.typography.bodySmall)
                                Text("• Per serving — declared serving values or per-100 × serving size.", style = MaterialTheme.typography.bodySmall)
                                Text("• Your consumption — whole pack, 1/2, 1/3, 1 or 1/2 serving, or a custom g/ml amount, with remaining quantity and calories.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                STEP_SEARCH -> {
                    item {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { if (it.length <= 80) query = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Search idli, paneer, biscuits, atta…") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                        )
                    }
                    if (debouncedQuery.isBlank()) {
                        if (recents.isNotEmpty()) {
                            item {
                                Text("Recently used", style = MaterialTheme.typography.titleSmall)
                            }
                            items(recents, key = { "calc-recent-${it.id}" }) { food ->
                                FoodPickRow(food) {
                                    product = FoodCalculator.fromFood(food)
                                    thumbnail = null
                                    method = STEP_RESULT
                                }
                            }
                        } else {
                            item {
                                InfoBanner(
                                    text = "Type a food or brand name. LeanTrack searches the offline database first; online discovery is only used if you ask for it.",
                                    icon = Icons.Outlined.Info,
                                )
                            }
                        }
                        item {
                            SecondaryButton(
                                text = "Enter values manually instead",
                                onClick = { method = STEP_MANUAL },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    } else {
                        if (searching) {
                            item {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Searching offline database…", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (!searching && searchResults.isEmpty()) {
                            item {
                                InfoBanner(
                                    text = "No matches in the offline database for “$debouncedQuery”.",
                                    icon = Icons.Outlined.Info,
                                    container = MaterialTheme.colorScheme.tertiaryContainer,
                                    content = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            }
                        }
                        items(searchResults, key = { "calc-result-${it.food.id}" }) { match ->
                            FoodPickRow(match.food) {
                                product = FoodCalculator.fromFood(match.food)
                                thumbnail = null
                                method = STEP_RESULT
                            }
                        }
                        if (searchResults.isEmpty() && !searching) {
                            item {
                                SectionCard(title = "Not in the offline database?") {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (settings.discoveryEnabled) {
                                            Text(
                                                "Only the food name “$debouncedQuery” is sent to Open Food Facts or USDA. No personal data leaves the phone.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            val status = latestRequest?.status
                                            when (status) {
                                                DiscoveryStatus.PENDING -> Row(verticalAlignment = Alignment.CenterVertically) {
                                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                                    Spacer(Modifier.width(8.dp))
                                                    Text("Searching online providers…", style = MaterialTheme.typography.bodySmall)
                                                }
                                                DiscoveryStatus.NOT_FOUND -> Text("No online match was found. Enter the label values manually.", style = MaterialTheme.typography.bodySmall)
                                                DiscoveryStatus.FAILED -> Text(
                                                    "Online lookup failed${latestRequest?.error?.let { ": $it" } ?: ""}.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                                else -> Unit
                                            }
                                            SecondaryButton(
                                                text = "Search online for “$debouncedQuery”",
                                                onClick = {
                                                    scope.launch {
                                                        val outcome = vm.container.discoveryRepository.requestDiscovery(debouncedQuery, manual = true)
                                                        discoverMessage = when (outcome) {
                                                            is EnqueueOutcome.Enqueued -> "Searching online for “$debouncedQuery”…"
                                                            EnqueueOutcome.AlreadyPending -> "Already searching online…"
                                                            is EnqueueOutcome.AlreadyFound -> {
                                                                product = FoodCalculator.fromFood(outcome.food)
                                                                thumbnail = null
                                                                method = STEP_RESULT
                                                                null
                                                            }
                                                            is EnqueueOutcome.Cooldown -> "Not found recently. Try again later or enter it manually."
                                                            is EnqueueOutcome.Skipped -> outcome.reason
                                                            EnqueueOutcome.Disabled -> "Online discovery is turned off in Profile & settings."
                                                        }
                                                        if (outcome is EnqueueOutcome.AlreadyFound) refreshTick++
                                                    }
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                                icon = Icons.Outlined.AutoAwesome,
                                            )
                                        } else {
                                            Text(
                                                "Online discovery is turned off. Turn it on in Profile & settings, or enter the values manually.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        TextButton(onClick = { method = STEP_MANUAL }) {
                                            Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Enter manually instead")
                                        }
                                        discoverMessage?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                                    }
                                }
                            }
                        }
                    }
                }

                STEP_MANUAL -> {
                    item {
                        ProductForm(
                            prefill = CalcFormPrefill(),
                            uncertainFields = emptySet(),
                            title = "Nutrition values",
                            subtitle = "Enter values as they appear on the label or recipe. Leave unknown fields blank — blank is not treated as zero.",
                            submitLabel = "Calculate calories & macros",
                            onSubmit = { built ->
                                product = built
                                thumbnail = null
                                method = STEP_RESULT
                            },
                        )
                    }
                }

                STEP_EDIT -> {
                    val current = product
                    if (current == null) {
                        item {
                            Text("No product selected.", style = MaterialTheme.typography.bodyMedium)
                        }
                    } else {
                        item {
                            ProductForm(
                                prefill = prefillFromProduct(current),
                                uncertainFields = current.uncertainFields,
                                title = "Correct values",
                                subtitle = "Fields flagged by OCR are highlighted. Check them against the label photo or original text below.",
                                submitLabel = "Save corrected values",
                                onSubmit = { built ->
                                    // The edit form shows calories as a prefilled number. If the user didn't
                                    // change the energy figure, keep an honest "estimated from macros" or
                                    // "converted from kJ" marker instead of turning it into a declared value.
                                    val originalKcal = current.per100?.caloriesKcal
                                        ?: current.perServing?.caloriesKcal
                                        ?: current.perPackage?.caloriesKcal
                                    val builtKcal = built.per100?.caloriesKcal
                                        ?: built.perServing?.caloriesKcal
                                        ?: built.perPackage?.caloriesKcal
                                    val energyUnchanged = originalKcal != null && builtKcal != null &&
                                        abs(originalKcal - builtKcal) < 0.01
                                    val preserveEstimate = current.isEstimate && energyUnchanged
                                    val energySource = when {
                                        preserveEstimate -> current.energySource
                                        current.energySource == EnergySource.CONVERTED_FROM_KJ && energyUnchanged -> EnergySource.CONVERTED_FROM_KJ
                                        else -> built.energySource
                                    }
                                    product = built.copy(
                                        originalLabelText = current.originalLabelText,
                                        sourceLabel = when {
                                            current.originalLabelText != null -> "Nutrition label scan (user corrected)"
                                            current.brand != null && current.sourceLabel == "Offline food database" -> current.sourceLabel
                                            else -> current.sourceLabel
                                        },
                                        confidence = if (preserveEstimate || built.confidence == "low") "low" else "medium",
                                        warnings = built.warnings,
                                        uncertainFields = emptySet(),
                                        isEstimate = preserveEstimate,
                                        energySource = energySource,
                                    )
                                    method = STEP_RESULT
                                },
                                onCancel = { method = STEP_RESULT },
                            )
                        }
                        if (current.originalLabelText != null || thumbnail != null) {
                            item {
                                SectionCard(title = "Original label") {
                                    OriginalLabelContent(
                                        showOriginal = true,
                                        thumbnail = thumbnail,
                                        text = current.originalLabelText.orEmpty(),
                                    )
                                }
                            }
                        }
                    }
                }

                STEP_RESULT -> {
                    val p = product
                    if (p == null) {
                        item {
                            InfoBanner(
                                text = "No product selected. Go back and choose a label, food or manual entry.",
                                icon = Icons.Outlined.Info,
                            )
                        }
                    } else {
                        // ---- Product header ------------------------------------
                        item {
                            SectionCard {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(p.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                            if (!p.brand.isNullOrBlank()) {
                                                Text(p.brand, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        TextButton(onClick = { method = STEP_EDIT }) {
                                            Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Edit values")
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Pill(
                                            text = p.sourceLabel,
                                            container = MaterialTheme.colorScheme.primaryContainer,
                                            content = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                        Pill(
                                            text = when (p.confidence.lowercase()) {
                                                "high" -> "High confidence"
                                                "medium" -> "Medium confidence"
                                                else -> "Low confidence"
                                            },
                                            container = when (p.confidence.lowercase()) {
                                                "high" -> MaterialTheme.colorScheme.primaryContainer
                                                "medium" -> MaterialTheme.colorScheme.tertiaryContainer
                                                else -> MaterialTheme.colorScheme.surfaceVariant
                                            },
                                            content = when (p.confidence.lowercase()) {
                                                "high" -> MaterialTheme.colorScheme.onPrimaryContainer
                                                "medium" -> MaterialTheme.colorScheme.onTertiaryContainer
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                        if (p.isEstimate) {
                                            Pill(
                                                text = "Estimate",
                                                container = MaterialTheme.colorScheme.errorContainer,
                                                content = MaterialTheme.colorScheme.onErrorContainer,
                                            )
                                        }
                                    }
                                    Text(
                                        when (p.energySource) {
                                            EnergySource.DECLARED -> "Energy source: declared on the label."
                                            EnergySource.CONVERTED_FROM_KJ -> "Energy source: converted from kJ (÷ 4.184)."
                                            EnergySource.ESTIMATED_FROM_MACROS -> "Energy source: estimated from protein, carbs and fat (4/4/9 kcal/g) — not declared on the label."
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (p.isEstimate) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        // ---- Warnings / OCR review -----------------------------
                        if (p.warnings.isNotEmpty() || p.uncertainFields.isNotEmpty()) {
                            item {
                                SectionCard(title = "Check these details") {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (p.uncertainFields.isNotEmpty()) {
                                            InfoBanner(
                                                text = "Uncertain or missing values: ${p.uncertainFields.joinToString(", ") { fieldLabel(it) }}. Tap Edit values to correct them — highlighted fields are flagged.",
                                                icon = Icons.Outlined.Info,
                                                container = MaterialTheme.colorScheme.tertiaryContainer,
                                                content = MaterialTheme.colorScheme.onTertiaryContainer,
                                            )
                                        }
                                        p.warnings.forEach { warning ->
                                            Text("• $warning", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (p.originalLabelText != null) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                TextButton(onClick = onOpenScan) { Text("Retry scan / crop photo") }
                                                TextButton(onClick = { method = STEP_EDIT }) { Text("Enter values manually") }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // ---- 1. Entire product --------------------------------
                        item {
                            val packageValues = p.perPackage ?: p.resolvedPackageGrams?.let { g -> p.per100?.scaled(g / 100.0) }
                            val packageKcal = packageValues?.bestCaloriesKcal() ?: FoodCalculator.packageCaloriesKcal(p)
                            SectionCard(
                                title = "Entire product",
                                subtitle = if (p.resolvedPackageGrams != null) "Whole pack · ${Format.grams(p.resolvedPackageGrams!!)} ${p.unit}" else "Whole pack",
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (packageKcal != null) {
                                        Row(verticalAlignment = Alignment.Bottom) {
                                            Text(
                                                packageKcal.roundToInt().toString(),
                                                style = MaterialTheme.typography.headlineLarge,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("kcal in the whole pack", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        NutrientGrid(packageValues)
                                        if (p.resolvedPackageGrams == null) {
                                            Text(
                                                "The label declares per-pack values but not the pack weight. Add the package weight to see how much remains after a portion.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.tertiary,
                                            )
                                        } else if (p.perPackage == null) {
                                            Text(
                                                "Calculated from per-100 ${p.unit} values × ${Format.grams(p.resolvedPackageGrams!!)} ${p.unit}.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        } else {
                                            Text(
                                                "Declared per-pack values (net ${Format.grams(p.resolvedPackageGrams!!)} ${p.unit}).",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    } else {
                                        Text(
                                            "Package weight is missing. Enter it to calculate calories for the whole pack.",
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                    if (p.resolvedPackageGrams == null || p.perPackage == null) {
                                        val parsed = packageWeightInput.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            NumberField(
                                                value = packageWeightInput,
                                                onValueChange = { packageWeightInput = it },
                                                label = "Package weight",
                                                suffix = p.unit,
                                                modifier = Modifier.weight(1f),
                                                isError = packageWeightInput.isNotBlank() && parsed == null,
                                                supportingText = if (packageWeightInput.isNotBlank() && parsed == null) "Enter a weight above zero" else null,
                                            )
                                        }
                                        SecondaryButton(
                                            text = "Set package weight",
                                            onClick = { parsed?.let { product = FoodCalculator.withPackageWeight(p, it) } },
                                            enabled = parsed != null,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }

                        // ---- 2. Per serving ------------------------------------
                        item {
                            val servingValues = p.perServing
                                ?: p.resolvedServingGrams?.let { g -> p.per100?.scaled(g / 100.0) }
                            val servingKcal = servingValues?.bestCaloriesKcal() ?: FoodCalculator.servingCaloriesKcal(p)
                            SectionCard(
                                title = "Per serving",
                                subtitle = when {
                                    p.resolvedServingGrams != null -> "1 serving · ${Format.grams(p.resolvedServingGrams!!)} ${p.unit}"
                                    p.resolvedServingsPerPackage != null -> "1 serving"
                                    else -> "Serving size not declared"
                                },
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (servingKcal != null) {
                                        Row(verticalAlignment = Alignment.Bottom) {
                                            Text(
                                                servingKcal.roundToInt().toString(),
                                                style = MaterialTheme.typography.headlineLarge,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("kcal per serving", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        NutrientGrid(servingValues)
                                        p.resolvedServingsPerPackage?.let { count ->
                                            Text(
                                                "About ${Format.grams(count)} serving${if (count >= 1.995) "s" else ""} per pack.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        if (p.resolvedServingGrams == null) {
                                            Text(
                                                "Serving weight is missing. Add it so per-serving values can be converted to per 100 ${p.unit} and logged to the diary.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.tertiary,
                                            )
                                        }
                                    } else {
                                        Text(
                                            "Serving size is missing. Enter the serving weight in ${p.unit} to see per-serving calories.",
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                    if (p.resolvedServingGrams == null) {
                                        val parsed = servingWeightInput.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
                                        NumberField(
                                            value = servingWeightInput,
                                            onValueChange = { servingWeightInput = it },
                                            label = "Serving size",
                                            suffix = p.unit,
                                            modifier = Modifier.fillMaxWidth(),
                                            isError = servingWeightInput.isNotBlank() && parsed == null,
                                            supportingText = if (servingWeightInput.isNotBlank() && parsed == null) "Enter a serving size above zero" else null,
                                        )
                                        SecondaryButton(
                                            text = "Set serving size",
                                            onClick = { parsed?.let { product = FoodCalculator.withServingWeight(p, it) } },
                                            enabled = parsed != null,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }

                        // ---- 3. Your consumption -------------------------------
                        item {
                            val presets = listOf("Whole pack", "Half pack", "1/3 pack", "1 serving", "1/2 serving", "Custom")
                            val packageAvailable = FoodCalculator.packageCaloriesKcal(p) != null
                            val servingAvailable = FoodCalculator.servingCaloriesKcal(p) != null
                            val amount: ConsumptionAmount? = when (preset) {
                                "Whole pack" -> if (packageAvailable) ConsumptionAmount.PackageFraction(1.0) else null
                                "Half pack" -> if (packageAvailable) ConsumptionAmount.PackageFraction(0.5) else null
                                "1/3 pack" -> if (packageAvailable) ConsumptionAmount.PackageFraction(1.0 / 3.0) else null
                                "1 serving" -> if (servingAvailable) ConsumptionAmount.Servings(1.0) else null
                                "1/2 serving" -> if (servingAvailable) ConsumptionAmount.Servings(0.5) else null
                                "Custom" -> when (customMode) {
                                    "Servings" -> customServings.toDoubleOrNull()?.let { if (it > 0) ConsumptionAmount.Servings(it) else null }
                                    else -> customAmount.toDoubleOrNull()?.let { if (it > 0) ConsumptionAmount.Grams(it) else null }
                                }
                                else -> null
                            }
                            val summary = amount?.let { FoodCalculator.summarize(p, it) }
                            SectionCard(
                                title = "Your consumption",
                                subtitle = "Updates live as you change the portion",
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ChipGroup(
                                        options = presets,
                                        selected = preset,
                                        onSelect = { preset = it },
                                        label = { it },
                                        enabled = { option ->
                                            when (option) {
                                                "Whole pack", "Half pack", "1/3 pack" -> packageAvailable
                                                "1 serving", "1/2 serving" -> servingAvailable
                                                else -> true
                                            }
                                        },
                                    )
                                    if (preset == "Custom") {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            SelectChip("Amount (${p.unit})", customMode == "Grams / ml", { customMode = "Grams / ml" }, Modifier.weight(1f))
                                            SelectChip("Servings", customMode == "Servings", { customMode = "Servings" }, Modifier.weight(1f), enabled = servingAvailable)
                                        }
                                        if (customMode == "Grams / ml") {
                                            NumberField(
                                                value = customAmount,
                                                onValueChange = { customAmount = it },
                                                label = "Custom amount",
                                                suffix = p.unit,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        } else {
                                            NumberField(
                                                value = customServings,
                                                onValueChange = { customServings = it },
                                                label = "Custom servings",
                                                suffix = "servings",
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                    when {
                                        amount == null -> Text(
                                            "Choose a portion size or enter a custom amount.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        summary != null && !summary.valid -> Text(
                                            summary.error ?: "Enter an amount greater than zero.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                        summary != null && summary.valid && summary.consumed != null -> {
                                            val consumedKcal = summary.consumed.bestCaloriesKcal() ?: 0.0
                                            val packageKcal = FoodCalculator.packageCaloriesKcal(p)
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                            ) {
                                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text(
                                                        "You're eating",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                                    )
                                                    Row(verticalAlignment = Alignment.Bottom) {
                                                        Text(
                                                            consumedKcal.roundToInt().toString(),
                                                            style = MaterialTheme.typography.headlineLarge,
                                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                            fontWeight = FontWeight.Bold,
                                                        )
                                                        Spacer(Modifier.width(6.dp))
                                                        Text("kcal", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                                    }
                                                    val amountText = buildList {
                                                        summary.consumedGrams?.let { add("${Format.grams(it)} ${p.unit}") }
                                                        summary.consumedServings?.takeIf { it > 0.01 }?.let {
                                                            add("${Format.grams(it)} serving${if (it >= 1.995) "s" else ""}")
                                                        }
                                                        if (isEmpty()) add("portion")
                                                    }.joinToString(" · ")
                                                    Text(amountText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f))
                                                }
                                            }
                                            NutrientGrid(summary.consumed)
                                            // Remaining in pack
                                            val pkgGrams = p.resolvedPackageGrams
                                            if (summary.remainingGrams != null && summary.remainingCaloriesKcal != null) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceContainer)
                                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text("Remaining in pack", style = MaterialTheme.typography.labelLarge)
                                                        val pct = summary.remainingFraction?.let { ((1.0 - it) * 100.0).coerceIn(0.0, 100.0) }
                                                        Text(
                                                            "${Format.grams(summary.remainingGrams!!)} ${p.unit} left" +
                                                                (if (pct != null) " · ${pct.roundToInt()}% eaten" else ""),
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                    Text(
                                                        "${summary.remainingCaloriesKcal!!.roundToInt()} kcal",
                                                        style = MaterialTheme.typography.titleMedium,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        fontWeight = FontWeight.Bold,
                                                    )
                                                }
                                            } else if (pkgGrams == null) {
                                                Text(
                                                    "Add the package weight above to see how much of the pack remains.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            if (packageKcal != null && consumedKcal > packageKcal + 1.0) {
                                                Text(
                                                    "This portion is more than one whole pack.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.tertiary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // ---- Optional diary logging -----------------------------
                        item {
                            val presetsList = listOf("Whole pack", "Half pack", "1/3 pack", "1 serving", "1/2 serving", "Custom")
                            val packageAvailable = FoodCalculator.packageCaloriesKcal(p) != null
                            val servingAvailable = FoodCalculator.servingCaloriesKcal(p) != null
                            val amount: ConsumptionAmount? = when (preset) {
                                "Whole pack" -> if (packageAvailable) ConsumptionAmount.PackageFraction(1.0) else null
                                "Half pack" -> if (packageAvailable) ConsumptionAmount.PackageFraction(0.5) else null
                                "1/3 pack" -> if (packageAvailable) ConsumptionAmount.PackageFraction(1.0 / 3.0) else null
                                "1 serving" -> if (servingAvailable) ConsumptionAmount.Servings(1.0) else null
                                "1/2 serving" -> if (servingAvailable) ConsumptionAmount.Servings(0.5) else null
                                "Custom" -> when (customMode) {
                                    "Servings" -> customServings.toDoubleOrNull()?.let { if (it > 0) ConsumptionAmount.Servings(it) else null }
                                    else -> customAmount.toDoubleOrNull()?.let { if (it > 0) ConsumptionAmount.Grams(it) else null }
                                }
                                else -> null
                            }
                            val summary = amount?.let { FoodCalculator.summarize(p, it) }
                            val consumedGrams = summary?.takeIf { it.valid }?.consumedGrams
                            val per100 = FoodCalculator.per100Nutrition(p)
                            val canLog = summary?.valid == true && summary.consumed != null && consumedGrams != null && per100 != null
                            SectionCard(
                                title = "Add to Food Diary (optional)",
                                subtitle = "Only the portion you confirm is logged — the whole pack is never logged automatically",
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (summary?.valid == true && !canLog) {
                                        InfoBanner(
                                            text = "Add the serving size or package weight above so this portion can be converted to grams before it can be logged.",
                                            icon = Icons.Outlined.Info,
                                            container = MaterialTheme.colorScheme.tertiaryContainer,
                                            content = MaterialTheme.colorScheme.onTertiaryContainer,
                                        )
                                    }
                                    Text("Meal", style = MaterialTheme.typography.labelLarge)
                                    ChipGroup(
                                        options = MealType.entries.toList(),
                                        selected = MealType.valueOf(mealName),
                                        onSelect = { mealName = it.name },
                                        label = { it.label },
                                    )
                                    PrimaryButton(
                                        text = if (canLog) {
                                            "Add ${summary!!.consumed!!.bestCaloriesKcal()?.roundToInt() ?: 0} kcal to diary"
                                        } else "Add portion to diary",
                                        onClick = { showLogConfirm = true },
                                        enabled = canLog && !logging,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    logError?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                    }
                                    logMessage?.let { msg ->
                                        InfoBanner(
                                            text = msg,
                                            icon = Icons.Outlined.Info,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            SecondaryButton(
                                                text = "Open diary",
                                                onClick = onOpenDiary,
                                                modifier = Modifier.weight(1f),
                                            )
                                            SecondaryButton(
                                                text = "Log more",
                                                onClick = { logMessage = null },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // ---- Original label ------------------------------------
                        if (p.originalLabelText != null || thumbnail != null) {
                            item {
                                SectionCard(
                                    title = "Original label",
                                    actionLabel = if (showOriginal) "Hide" else "Show",
                                    onAction = { showOriginal = !showOriginal },
                                ) {
                                    if (showOriginal) {
                                        OriginalLabelContent(showOriginal = true, thumbnail = thumbnail, text = p.originalLabelText.orEmpty())
                                    } else {
                                        Text(
                                            "View the captured label image and the OCR text used for these numbers.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier.height(8.dp)) }
                    }
                }
            }
        }
    }

    // ----- Log confirmation dialog ----------------------------------------
    if (showLogConfirm) {
        val p = product
        val presetsList = listOf("Whole pack", "Half pack", "1/3 pack", "1 serving", "1/2 serving", "Custom")
        val packageAvailable = p != null && FoodCalculator.packageCaloriesKcal(p) != null
        val servingAvailable = p != null && FoodCalculator.servingCaloriesKcal(p) != null
        val amount: ConsumptionAmount? = if (p == null) null else when (preset) {
            "Whole pack" -> if (packageAvailable) ConsumptionAmount.PackageFraction(1.0) else null
            "Half pack" -> if (packageAvailable) ConsumptionAmount.PackageFraction(0.5) else null
            "1/3 pack" -> if (packageAvailable) ConsumptionAmount.PackageFraction(1.0 / 3.0) else null
            "1 serving" -> if (servingAvailable) ConsumptionAmount.Servings(1.0) else null
            "1/2 serving" -> if (servingAvailable) ConsumptionAmount.Servings(0.5) else null
            "Custom" -> when (customMode) {
                "Servings" -> customServings.toDoubleOrNull()?.let { if (it > 0) ConsumptionAmount.Servings(it) else null }
                else -> customAmount.toDoubleOrNull()?.let { if (it > 0) ConsumptionAmount.Grams(it) else null }
            }
            else -> null
        }
        val summary = if (p != null && amount != null) FoodCalculator.summarize(p, amount) else null
        val meal = MealType.valueOf(mealName)
        if (p != null && summary?.valid == true && summary.consumed != null && summary.consumedGrams != null) {
            val kcal = summary.consumed.bestCaloriesKcal() ?: 0.0
            AlertDialog(
                onDismissRequest = { if (!logging) showLogConfirm = false },
                title = { Text("Add to ${meal.label}?") },
                text = {
                    Text(
                        "Log ${Format.grams(summary.consumedGrams)} ${p.unit} (${kcal.roundToInt()} kcal) of ${p.name} to today's diary? " +
                            "Only this confirmed portion will be recorded.",
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = !logging,
                        onClick = {
                            val per100 = FoodCalculator.per100Nutrition(p)
                            if (per100 == null) {
                                logError = "Complete the serving/package weight so this portion can be logged."
                                showLogConfirm = false
                                return@TextButton
                            }
                            logging = true
                            logError = null
                            scope.launch {
                                try {
                                    val unit = p.unit
                                    val servings = buildList {
                                        p.resolvedServingGrams?.let { add(ServingSize("1 serving", it)) }
                                        add(ServingSize("100 $unit", 100.0))
                                    }.distinctBy { it.grams }
                                    val food = Food(
                                        id = logFoodId,
                                        name = p.name.ifBlank { "Calculated food" },
                                        category = FoodCategory.PACKAGED_FOODS.key,
                                        cuisine = "packaged",
                                        nutritionBasis = if (p.basisUnit == "ml") "per_100ml" else "per_100g",
                                        nutrition = per100,
                                        servingSizes = servings,
                                        source = "Food Calorie Calculator · ${p.sourceLabel}",
                                        sourceId = "calculator",
                                        confidence = if (p.isEstimate || p.confidence == "low") "low" else "medium",
                                        verifiedDate = LocalDate.now().toString(),
                                        verificationStatus = "user_confirmed_calculation",
                                        isPackaged = true,
                                        brand = p.brand,
                                        origin = FoodOrigin.CUSTOM,
                                        energyDerived = p.isEstimate,
                                        method = "Calculated in Food Calorie Calculator; user confirmed consumed portion",
                                    )
                                    val saved = vm.container.foodRepository.saveCustomFood(food)
                                    val label = when (preset) {
                                        "Whole pack" -> "Whole pack"
                                        "Half pack" -> "1/2 pack"
                                        "1/3 pack" -> "1/3 pack"
                                        "1 serving" -> "1 serving"
                                        "1/2 serving" -> "1/2 serving"
                                        else -> if (customMode == "Servings") "Custom servings" else "Custom amount"
                                    }
                                    vm.container.diaryRepository.addFood(
                                        food = saved,
                                        quantityGrams = summary.consumedGrams,
                                        meal = meal,
                                        dateEpochDay = LocalDate.now().toEpochDay(),
                                        servingLabel = label,
                                        servingCount = summary.consumedServings ?: 0.0,
                                    )
                                    logMessage = "Added ${kcal.roundToInt()} kcal (${Format.grams(summary.consumedGrams)} ${p.unit}) to ${meal.label.lowercase()}."
                                    showLogConfirm = false
                                } catch (e: Exception) {
                                    logError = e.message ?: "Could not add this portion to the diary."
                                    showLogConfirm = false
                                } finally {
                                    logging = false
                                }
                            }
                        },
                    ) { Text("Add to diary") }
                },
                dismissButton = {
                    TextButton(enabled = !logging, onClick = { showLogConfirm = false }) { Text("Cancel") }
                },
            )
        }
    }
}

@Composable
private fun MethodCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    SectionCard(modifier = Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun FoodPickRow(food: Food, onClick: () -> Unit) {
    val per100 = food.nutrition.caloriesKcal
    val serving = food.servingSizes.firstOrNull { it.grams > 0 && abs(it.grams - 100.0) > 0.01 }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(food.categoryEnum.emoji, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(food.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = buildList {
                if (!food.brand.isNullOrBlank()) add(food.brand!!)
                if (food.origin == FoodOrigin.CUSTOM) add("My food")
                if (food.origin == FoodOrigin.DISCOVERED) add("Online")
            }.joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                "${per100.roundToInt()} kcal / 100 ${food.basisUnit}" +
                    (serving?.let { " · ${Format.grams(food.nutrition.caloriesKcal * it.grams / 100.0)} kcal per ${it.label}" } ?: ""),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun NutrientGrid(values: NutrientValues?) {
    if (values == null) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            StatTile("Protein", valueText(values.proteinG), Modifier.weight(1f), sub = "g")
            StatTile("Carbs", valueText(values.carbsG), Modifier.weight(1f), sub = "g", accent = MaterialTheme.colorScheme.tertiary)
            StatTile("Fat", valueText(values.fatG), Modifier.weight(1f), sub = "g", accent = MaterialTheme.colorScheme.secondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            MiniNutrient("Fibre", values.fiberG, "g", Modifier.weight(1f))
            MiniNutrient("Total sugars", values.sugarG, "g", Modifier.weight(1f))
            MiniNutrient("Added sugars", values.addedSugarG, "g", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            MiniNutrient("Saturated fat", values.saturatedFatG, "g", Modifier.weight(1f))
            MiniNutrient("Trans fat", values.transFatG, "g", Modifier.weight(1f))
            MiniNutrient("Sodium", values.sodiumMg, "mg", Modifier.weight(1f))
        }
    }
}

@Composable
private fun MiniNutrient(label: String, value: Double?, unit: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(
            if (value == null) "—" else "${Format.grams(value)} $unit",
            style = MaterialTheme.typography.labelLarge,
            color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun valueText(value: Double?): String = if (value == null) "—" else Format.grams(value)

@Composable
private fun OriginalLabelContent(showOriginal: Boolean, thumbnail: Bitmap?, text: String) {
    if (!showOriginal) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        thumbnail?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Original nutrition label photo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(12.dp)),
            )
        }
        if (text.isNotBlank()) {
            Text("OCR text", style = MaterialTheme.typography.labelLarge)
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text("No OCR text was captured.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun fieldLabel(key: String): String = when (key) {
    "energy" -> "Energy"
    "protein" -> "Protein"
    "carbs" -> "Carbohydrates"
    "fat" -> "Fat"
    "saturated_fat" -> "Saturated fat"
    "trans_fat" -> "Trans fat"
    "fiber" -> "Fibre"
    "sugar" -> "Sugar"
    "added_sugar" -> "Added sugar"
    "sodium" -> "Sodium"
    "serving_size" -> "Serving size"
    "package_weight" -> "Package weight"
    else -> key
}

private data class CalcFormPrefill(
    val name: String = "",
    val brand: String = "",
    val basisChoice: String = "per100g",
    val kcal: String = "",
    val kj: String = "",
    val protein: String = "",
    val carbs: String = "",
    val fat: String = "",
    val saturatedFat: String = "",
    val transFat: String = "",
    val fiber: String = "",
    val sugar: String = "",
    val addedSugar: String = "",
    val sodium: String = "",
    val servingGrams: String = "",
    val servingsPerPackage: String = "",
    val packageGrams: String = "",
)

private fun prefillFromProduct(p: CalorieProduct): CalcFormPrefill {
    val usePerServing = p.per100 == null && p.perServing != null
    val usePerPack = p.per100 == null && p.perServing == null && p.perPackage != null
    val values = when {
        usePerServing -> p.perServing
        usePerPack -> p.perPackage
        else -> p.per100 ?: p.perServing
    }
    val liquid = p.basisUnit == "ml"
    val choice = when {
        usePerServing && liquid -> "perServingMl"
        usePerServing -> "perServingG"
        usePerPack && liquid -> "perPackMl"
        usePerPack -> "perPackG"
        liquid -> "per100ml"
        else -> "per100g"
    }
    return CalcFormPrefill(
        name = p.name,
        brand = p.brand.orEmpty(),
        basisChoice = choice,
        kcal = textFor(values?.caloriesKcal),
        protein = textFor(values?.proteinG),
        carbs = textFor(values?.carbsG),
        fat = textFor(values?.fatG),
        saturatedFat = textFor(values?.saturatedFatG),
        transFat = textFor(values?.transFatG),
        fiber = textFor(values?.fiberG),
        sugar = textFor(values?.sugarG),
        addedSugar = textFor(values?.addedSugarG),
        sodium = textFor(values?.sodiumMg),
        servingGrams = textFor(p.resolvedServingGrams),
        servingsPerPackage = textFor(p.resolvedServingsPerPackage),
        packageGrams = textFor(p.packageGrams),
    )
}

private fun textFor(value: Double?): String {
    if (value == null || value.isNaN()) return ""
    return if (abs(value - value.roundToInt()) < 0.005) value.roundToInt().toString()
    else String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
}

@Composable
private fun ProductForm(
    prefill: CalcFormPrefill,
    uncertainFields: Set<String>,
    title: String,
    subtitle: String,
    submitLabel: String,
    onSubmit: (CalorieProduct) -> Unit,
    onCancel: (() -> Unit)? = null,
) {
    var name by remember(prefill) { mutableStateOf(prefill.name) }
    var brand by remember(prefill) { mutableStateOf(prefill.brand) }
    var basisChoice by remember(prefill) { mutableStateOf(prefill.basisChoice) }
    var kcal by remember(prefill) { mutableStateOf(prefill.kcal) }
    var kj by remember(prefill) { mutableStateOf(prefill.kj) }
    var protein by remember(prefill) { mutableStateOf(prefill.protein) }
    var carbs by remember(prefill) { mutableStateOf(prefill.carbs) }
    var fat by remember(prefill) { mutableStateOf(prefill.fat) }
    var saturatedFat by remember(prefill) { mutableStateOf(prefill.saturatedFat) }
    var transFat by remember(prefill) { mutableStateOf(prefill.transFat) }
    var fiber by remember(prefill) { mutableStateOf(prefill.fiber) }
    var sugar by remember(prefill) { mutableStateOf(prefill.sugar) }
    var addedSugar by remember(prefill) { mutableStateOf(prefill.addedSugar) }
    var sodium by remember(prefill) { mutableStateOf(prefill.sodium) }
    var servingGrams by remember(prefill) { mutableStateOf(prefill.servingGrams) }
    var servingsPerPackage by remember(prefill) { mutableStateOf(prefill.servingsPerPackage) }
    var packageGrams by remember(prefill) { mutableStateOf(prefill.packageGrams) }
    var showErrors by remember { mutableStateOf(false) }

    val isLiquid = basisChoice == "per100ml" || basisChoice == "perServingMl" || basisChoice == "perPackMl"
    val isPerServing = basisChoice.startsWith("perServing")
    val isPerPack = basisChoice.startsWith("perPack")
    val unit = if (isLiquid) "ml" else "g"
    val basisOptions = buildList {
        add("per100g"); add("per100ml"); add("perServingG"); add("perServingMl")
        if (isPerPack || prefill.basisChoice.startsWith("perPack")) {
            add("perPackG"); add("perPackMl")
        }
    }

    fun num(text: String): Double? =
        text.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 && it <= 100_000.0 }

    val numericFields = listOf(
        "Calories" to kcal, "Energy (kJ)" to kj, "Protein" to protein, "Carbohydrates" to carbs,
        "Fat" to fat, "Saturated fat" to saturatedFat, "Trans fat" to transFat, "Fibre" to fiber,
        "Sugar" to sugar, "Added sugar" to addedSugar, "Sodium" to sodium,
        "Serving size" to servingGrams, "Servings per package" to servingsPerPackage, "Package weight" to packageGrams,
    )
    val badField = numericFields.firstOrNull { it.second.isNotBlank() && num(it.second) == null }
    val kcalVal = num(kcal)
    val kjVal = num(kj)
    val pVal = num(protein)
    val cVal = num(carbs)
    val fVal = num(fat)
    val allMacros = pVal != null && cVal != null && fVal != null
    val hasEnergy = kcalVal != null || kjVal != null
    val nameOk = name.isNotBlank()
    val canSubmit = nameOk && badField == null && (hasEnergy || allMacros)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = title, subtitle = subtitle) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextInputField(
                    value = name,
                    onValueChange = { name = it },
                    label = "Product name *",
                    modifier = Modifier.fillMaxWidth(),
                    isError = showErrors && !nameOk,
                    supportingText = if (showErrors && !nameOk) "Give this product a name" else null,
                )
                TextInputField(
                    value = brand,
                    onValueChange = { brand = it },
                    label = "Brand (optional)",
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Values are printed", style = MaterialTheme.typography.labelLarge)
                ChipGroup(
                    options = basisOptions,
                    selected = basisChoice,
                    onSelect = { basisChoice = it },
                    label = {
                        when (it) {
                            "per100g" -> "Per 100 g"
                            "per100ml" -> "Per 100 ml"
                            "perServingG" -> "Per serving (g)"
                            "perServingMl" -> "Per serving (ml)"
                            "perPackG" -> "Per pack (g)"
                            else -> "Per pack (ml)"
                        }
                    },
                )
            }
        }

        SectionCard(title = "Energy & macronutrients", subtitle = "Leave a field blank if it is not printed — blank stays missing, 0 stays zero") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(
                        value = kcal,
                        onValueChange = { kcal = it },
                        label = if (uncertainFields.contains("energy")) "Calories ⚠" else "Calories (kcal)",
                        suffix = "kcal",
                        modifier = Modifier.weight(1f),
                        isError = showErrors && kcal.isNotBlank() && kcalVal == null || uncertainFields.contains("energy"),
                        supportingText = if (uncertainFields.contains("energy")) "Check against the label" else null,
                    )
                    NumberField(
                        value = kj,
                        onValueChange = { kj = it },
                        label = "or Energy (kJ)",
                        suffix = "kJ",
                        modifier = Modifier.weight(1f),
                        isError = showErrors && kj.isNotBlank() && kjVal == null,
                    )
                }
                Text(
                    "If only kJ is printed, enter it here. If kcal is blank and protein, carbs and fat are filled, calories are estimated from macros and marked as an estimate.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FormNumber(protein, { protein = it }, "Protein", unit, uncertainFields.contains("protein"), Modifier.weight(1f))
                    FormNumber(carbs, { carbs = it }, "Carbohydrates", unit, uncertainFields.contains("carbs"), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FormNumber(fat, { fat = it }, "Fat", unit, uncertainFields.contains("fat"), Modifier.weight(1f))
                    FormNumber(saturatedFat, { saturatedFat = it }, "Saturated fat", unit, uncertainFields.contains("saturated_fat"), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FormNumber(transFat, { transFat = it }, "Trans fat", unit, uncertainFields.contains("trans_fat"), Modifier.weight(1f))
                    FormNumber(sugar, { sugar = it }, "Total sugars", unit, uncertainFields.contains("sugar"), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FormNumber(addedSugar, { addedSugar = it }, "Added sugars", unit, uncertainFields.contains("added_sugar"), Modifier.weight(1f))
                    FormNumber(fiber, { fiber = it }, "Fibre", unit, uncertainFields.contains("fiber"), Modifier.weight(1f))
                }
                FormNumber(sodium, { sodium = it }, "Sodium", "mg", uncertainFields.contains("sodium"), Modifier.fillMaxWidth())
            }
        }

        SectionCard(title = "Serving & package", subtitle = "Used to show per-serving, whole-pack and remaining quantities") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FormNumber(servingGrams, { servingGrams = it }, "Serving size", unit, uncertainFields.contains("serving_size"), Modifier.weight(1f))
                    FormNumber(servingsPerPackage, { servingsPerPackage = it }, "Servings per pack", "", false, Modifier.weight(1f))
                }
                FormNumber(packageGrams, { packageGrams = it }, "Net / package weight", unit, uncertainFields.contains("package_weight"), Modifier.fillMaxWidth())
                if (packageGrams.isBlank() && servingGrams.isNotBlank() && servingsPerPackage.isNotBlank()) {
                    val sg = num(servingGrams)
                    val sp = num(servingsPerPackage)
                    if (sg != null && sp != null) {
                        Text(
                            "Package weight will be ${Format.grams(sg * sp)} $unit (serving size × servings per pack).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (showErrors && !canSubmit) {
            InfoBanner(
                text = when {
                    !nameOk -> "Add a product name."
                    badField != null -> "${badField!!.first} must be a valid number of zero or more."
                    else -> "Enter calories/kJ, or fill in protein, carbohydrates and fat so calories can be estimated."
                },
                icon = Icons.Outlined.Info,
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
            )
        }

        PrimaryButton(
            text = submitLabel,
            onClick = {
                showErrors = true
                if (!canSubmit) return@PrimaryButton
                val basis = when {
                    isPerServing -> LabelBasis.PER_SERVING
                    isPerPack -> LabelBasis.PER_PACK
                    isLiquid -> LabelBasis.PER_100ML
                    else -> LabelBasis.PER_100G
                }
                onSubmit(
                    FoodCalculator.fromManual(
                        name = name,
                        brand = brand,
                        basis = basis,
                        energyKcal = kcalVal,
                        energyKj = kjVal,
                        proteinG = pVal,
                        carbsG = cVal,
                        fatG = fVal,
                        saturatedFatG = num(saturatedFat),
                        transFatG = num(transFat),
                        fiberG = num(fiber),
                        sugarG = num(sugar),
                        addedSugarG = num(addedSugar),
                        sodiumMg = num(sodium),
                        servingGrams = num(servingGrams),
                        servingsPerPackage = num(servingsPerPackage),
                        packageGrams = num(packageGrams),
                        isLiquid = isLiquid,
                    )
                )
            },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Outlined.Calculate,
        )
        onCancel?.let {
            SecondaryButton(
                text = "Cancel",
                onClick = it,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun FormNumber(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    suffix: String,
    uncertain: Boolean,
    modifier: Modifier = Modifier,
) {
    val parsed = value.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
    NumberField(
        value = value,
        onValueChange = onValueChange,
        label = if (uncertain) "$label ⚠" else label,
        suffix = suffix.ifBlank { null },
        modifier = modifier,
        isError = uncertain || (value.isNotBlank() && (parsed == null || !parsed.isFinite() || parsed < 0.0)),
        supportingText = if (uncertain) "OCR uncertain — check" else null,
    )
}
