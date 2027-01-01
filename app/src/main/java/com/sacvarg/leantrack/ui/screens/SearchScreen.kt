package com.sacvarg.leantrack.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.RestaurantMenu
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.FoodCategory
import com.sacvarg.leantrack.core.model.FoodOrigin
import com.sacvarg.leantrack.core.model.MealType
import com.sacvarg.leantrack.data.db.DiscoveryRequestEntity
import com.sacvarg.leantrack.data.db.DiscoveryStatus
import com.sacvarg.leantrack.data.repository.EnqueueOutcome
import com.sacvarg.leantrack.data.repository.FoodSort
import com.sacvarg.leantrack.search.FoodMatch
import com.sacvarg.leantrack.search.SearchResponse
import com.sacvarg.leantrack.ui.AppViewModel
import com.sacvarg.leantrack.ui.components.EmptyState
import com.sacvarg.leantrack.ui.components.InfoBanner
import com.sacvarg.leantrack.ui.components.Pill
import com.sacvarg.leantrack.ui.components.SectionCard
import com.sacvarg.leantrack.ui.components.SelectChip
import com.sacvarg.leantrack.ui.theme.MacroColors
import com.sacvarg.leantrack.ui.util.Format
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
fun SearchScreen(
    vm: AppViewModel,
    dateEpochDay: Long,
    initialMeal: MealType,
    onBack: () -> Unit,
    onAdded: () -> Unit,
    onCreateCustom: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenCalculator: () -> Unit = {},
) {
    val date = remember(dateEpochDay) { LocalDate.ofEpochDay(dateEpochDay) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var debouncedQuery by remember { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var sortName by rememberSaveable { mutableStateOf(FoodSort.RELEVANCE.name) }
    val sort = FoodSort.valueOf(sortName)
    var response by remember { mutableStateOf<SearchResponse?>(null) }
    var searching by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Food?>(null) }
    var discoverMessage by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableStateOf(0) }

    val recents by remember { vm.container.foodRepository.observeRecentlyUsed(10) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val userFoods by remember { vm.container.foodRepository.observeUserFoods() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val latestRequest: DiscoveryRequestEntity? by remember(debouncedQuery) {
        vm.container.discoveryRepository.observeLatest(debouncedQuery)
    }.collectAsStateWithLifecycle(initialValue = null)

    LaunchedEffect(query) {
        delay(140)
        debouncedQuery = query.trim()
    }

    LaunchedEffect(debouncedQuery, category, sortName, refreshTick, latestRequest?.status, latestRequest?.updatedAt) {
        searching = true
        response = vm.container.foodRepository.search(debouncedQuery, category, sort)
        searching = false
    }

    LaunchedEffect(latestRequest?.status, latestRequest?.updatedAt) {
        if (latestRequest?.status == DiscoveryStatus.COMPLETED) {
            vm.container.foodRepository.refresh()
            refreshTick++
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { if (it.length <= 80) query = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Search idli, dosa, paneer…") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )
                IconButton(onClick = onOpenCalculator) {
                    Icon(Icons.Outlined.Calculate, contentDescription = "Food Calorie Calculator", tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = onOpenScanner) {
                    Icon(Icons.Outlined.CameraAlt, contentDescription = "Scan barcode or label", tint = MaterialTheme.colorScheme.primary)
                }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onCreateCustom,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Custom food") },
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                val meal = initialMeal
                Text(
                    "Add to ${Format.relativeDay(date, LocalDate.now()).lowercase()} · ${meal.label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SelectChip(label = "All", selected = category == null, onClick = { category = null })
                    FoodCategory.entries.forEach { c ->
                        SelectChip(
                            label = "${c.emoji} ${c.label}",
                            selected = category == c.key,
                            onClick = { category = if (category == c.key) null else c.key },
                        )
                    }
                }
            }

            if (debouncedQuery.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Sort", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FoodSort.entries.forEach { s ->
                            SelectChip(label = s.label, selected = sort == s, onClick = { sortName = s.name })
                        }
                    }
                }
            }

            val current = response
            if (debouncedQuery.isNotEmpty()) {
                val matches = current?.results.orEmpty()
                if (searching && matches.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                        }
                    }
                }
                if (!searching && matches.isEmpty()) {
                    item {
                        SectionCard {
                            EmptyState(
                                icon = Icons.Outlined.SearchOff,
                                title = "No matches in the offline database",
                                message = if (settings.discoveryEnabled)
                                    "Try a simpler name, or search online providers for “$debouncedQuery”."
                                else "Try a simpler name or a different spelling. Online discovery is turned off in Settings.",
                            )
                        }
                    }
                }
                if (current?.message != null && matches.isNotEmpty()) {
                    item {
                        InfoBanner(text = current.message!!, icon = Icons.Outlined.Search)
                    }
                }
                items(matches, key = { it.food.id }) { match ->
                    FoodResultRow(match = match, query = debouncedQuery) { selected = match.food }
                }
                if (current != null && current.shouldDiscover) {
                    item {
                        DiscoveryCard(
                            query = debouncedQuery,
                            enabled = settings.discoveryEnabled,
                            latest = latestRequest,
                            message = discoverMessage,
                            onSearchOnline = {
                                scope.launch {
                                    val outcome = vm.container.discoveryRepository.requestDiscovery(debouncedQuery, manual = true)
                                    discoverMessage = when (outcome) {
                                        is EnqueueOutcome.Enqueued -> "Searching online for “$debouncedQuery”…"
                                        EnqueueOutcome.AlreadyPending -> "Already searching online for “$debouncedQuery”…"
                                        is EnqueueOutcome.AlreadyFound -> "Found online: ${outcome.food.name}"
                                        is EnqueueOutcome.Cooldown -> "Not found recently. Try again later or add it manually."
                                        is EnqueueOutcome.Skipped -> outcome.reason
                                        EnqueueOutcome.Disabled -> "Online discovery is turned off in Settings."
                                    }
                                    if (outcome is EnqueueOutcome.AlreadyFound) refreshTick++
                                }
                            },
                            onRetryManually = {
                                scope.launch {
                                    vm.container.discoveryRepository.requestDiscovery(debouncedQuery, manual = true)
                                    discoverMessage = "Searching online again…"
                                }
                            },
                        )
                    }
                }
                if (!searching && matches.isNotEmpty()) {
                    item {
                        TextButton(onClick = onCreateCustom, modifier = Modifier.fillMaxWidth()) {
                            Text("Can't find it? Create a custom food")
                        }
                    }
                }
            } else {
                // Browse mode: recently used, custom foods and category browse.
                if (recents.isNotEmpty()) {
                    item {
                        SectionTitle("Recently used", Icons.Outlined.History)
                    }
                    items(recents, key = { "recent-${it.id}" }) { food ->
                        FoodRowSimple(food) { selected = food }
                    }
                }
                if (userFoods.isNotEmpty()) {
                    item {
                        SectionTitle("My foods", Icons.Outlined.RestaurantMenu)
                    }
                    items(userFoods, key = { "mine-${it.id}" }) { food ->
                        FoodRowSimple(food) { selected = food }
                    }
                }
                val browse = current?.results.orEmpty()
                if (browse.isEmpty() && !searching && category == null && recents.isEmpty() && userFoods.isEmpty()) {
                    item {
                        SectionCard {
                            EmptyState(
                                icon = Icons.Outlined.Search,
                                title = "Search the food database",
                                message = "Type a dish, brand or regional name. Try “appam”, “thorans”, “atta”, “curd” or “biriyani”. You can also scan a barcode or nutrition label.",
                                actionLabel = "Scan a label",
                                onAction = onOpenScanner,
                            )
                        }
                    }
                } else if (browse.isNotEmpty()) {
                    item {
                        SectionTitle(
                            title = if (category == null) "Browse all foods" else FoodCategory.fromKey(category).label,
                            icon = Icons.Outlined.RestaurantMenu,
                            subtitle = "${browse.size}+ foods",
                        )
                    }
                    items(browse, key = { it.food.id }) { match ->
                        FoodRowSimple(match.food) { selected = match.food }
                    }
                }
            }
        }
    }

    selected?.let { food ->
        FoodDetailSheet(
            food = food,
            dateEpochDay = dateEpochDay,
            initialMeal = initialMeal,
            vm = vm,
            onDismiss = { selected = null },
            onAdded = {
                selected = null
                onAdded()
            },
            onDeleted = {
                selected = null
                refreshTick++
            },
        )
    }
}

@Composable
private fun SectionTitle(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, subtitle: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FoodResultRow(match: FoodMatch, query: String, onClick: () -> Unit) {
    FoodRow(food = match.food, onClick = onClick, badge = when (match.matchType) {
        com.sacvarg.leantrack.search.MatchType.FUZZY -> "Approximate"
        com.sacvarg.leantrack.search.MatchType.ALIAS -> "Matched “${match.matchedOn}”"
        else -> null
    })
}

@Composable
private fun FoodRowSimple(food: Food, onClick: () -> Unit) {
    FoodRow(food = food, onClick = onClick)
}

@Composable
private fun FoodRow(food: Food, onClick: () -> Unit, badge: String? = null) {
    val serving = food.defaultServing
    val servingKcal = if (serving.grams > 0) food.nutrition.caloriesKcal * serving.grams / 100.0 else food.nutrition.caloriesKcal
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(food.categoryEnum.emoji, style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(food.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = buildList {
                if (!food.brand.isNullOrBlank()) add(food.brand!!)
                add("${food.categoryEnum.label}")
                if (!food.region.isNullOrBlank()) add(food.region!!)
            }.joinToString(" · ")
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Pill(
                    text = when (food.confidence.lowercase()) {
                        "high" -> "High confidence"
                        "medium" -> "Medium confidence"
                        else -> "Low confidence"
                    },
                    container = when (food.confidence.lowercase()) {
                        "high" -> MaterialTheme.colorScheme.primaryContainer
                        "medium" -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    content = when (food.confidence.lowercase()) {
                        "high" -> MaterialTheme.colorScheme.onPrimaryContainer
                        "medium" -> MaterialTheme.colorScheme.onTertiaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (food.origin == FoodOrigin.CUSTOM) Pill("My food", container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer)
                if (food.origin == FoodOrigin.DISCOVERED) Pill("Online", container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer)
                if (!badge.isNullOrBlank()) Pill(badge)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                servingKcal.roundToInt().toString(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            Text("kcal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                serving.label.take(14),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DiscoveryCard(
    query: String,
    enabled: Boolean,
    latest: DiscoveryRequestEntity?,
    message: String?,
    onSearchOnline: () -> Unit,
    onRetryManually: () -> Unit,
) {
    SectionCard {
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Not in the offline database?", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                if (!enabled) {
                    Text(
                        "Online discovery is turned off. Turn it on in Profile → Online discovery to look up foods from Open Food Facts and USDA.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "LeanTrack can look up “$query” from Open Food Facts or USDA FoodData Central. Only the food name is sent — no personal data. Results are marked “Online” and medium confidence.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        when {
            !enabled -> Unit
            latest == null -> {
                TextButton(onClick = onSearchOnline) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Search online for “$query”")
                }
            }
            latest.status == DiscoveryStatus.PENDING -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Searching online providers…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            latest.status == DiscoveryStatus.COMPLETED -> {
                Text(
                    "Online search finished. Matching foods are shown above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            latest.status == DiscoveryStatus.NOT_FOUND -> {
                Text(
                    "No online match was found. You can create a custom food from the label instead.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            latest.status == DiscoveryStatus.FAILED -> {
                Text(
                    "Online lookup failed${latest.error?.let { ": $it" } ?: ""}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = onRetryManually) { Text("Try again") }
            }
        }
        if (!message.isNullOrBlank()) {
            Text(message, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
