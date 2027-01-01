package com.sacvarg.leantrack.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sacvarg.leantrack.BuildConfig
import com.sacvarg.leantrack.core.model.ThemeMode
import com.sacvarg.leantrack.data.export.DataExporter
import com.sacvarg.leantrack.data.seed.SeedState
import com.sacvarg.leantrack.ui.AppViewModel
import com.sacvarg.leantrack.ui.components.ChipGroup
import com.sacvarg.leantrack.ui.components.InfoBanner
import com.sacvarg.leantrack.ui.components.PrimaryButton
import com.sacvarg.leantrack.ui.components.SectionCard
import com.sacvarg.leantrack.ui.components.TextInputField
import com.sacvarg.leantrack.ui.util.Format
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(vm: AppViewModel) {
    val profile by vm.profile.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val seedState by vm.seedState.collectAsStateWithLifecycle()
    val manifest by vm.manifest.collectAsStateWithLifecycle()
    val pendingDiscovery by vm.discoveryPending.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current

    var draft by remember(profile) { mutableStateOf(profile.toDraft()) }
    var showErrors by remember { mutableStateOf(false) }
    var profileMessage by remember { mutableStateOf<String?>(null) }
    var usdaKey by remember(settings.usdaApiKeyOverride) { mutableStateOf(settings.usdaApiKeyOverride) }
    var keyMessage by remember { mutableStateOf<String?>(null) }
    val errors = remember(draft) { draft.validationErrors() }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                Text("Profile & settings", style = MaterialTheme.typography.headlineSmall)
                Text("Everything stays on this device — no account, no cloud.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        item {
            SectionCard(title = "Your details", subtitle = "Changes immediately recalculate your calorie and macro plan") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    NameSexAgeFields(draft, { draft = it }, if (showErrors) errors else emptyMap())
                    BodyFields(draft, { draft = it }, if (showErrors) errors else emptyMap())
                    PaceFields(draft, { draft = it })
                    profileMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    PrimaryButton(
                        text = "Save profile",
                        onClick = {
                            showErrors = true
                            val updated = draft.toProfileOrNull(profile)
                            if (updated == null) {
                                profileMessage = null
                                return@PrimaryButton
                            }
                            vm.saveProfile(updated, addWeightIfChanged = true) {
                                profileMessage = "Saved. Your plan now targets ${updated.targetWeightKg.toInt()} kg at ${Format.oneDecimal(updated.paceKgPerWeek)} kg/week desired pace."
                            }
                            showErrors = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Updating your weight here also adds today's weigh-in to your progress history.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            SectionCard(title = "Appearance") {
                ChipGroup(
                    options = ThemeMode.entries.toList(),
                    selected = settings.themeMode,
                    onSelect = { mode -> vm.updateSettings { it.copy(themeMode = mode) } },
                    label = { it.label },
                )
                Spacer(Modifier.height(6.dp))
                Text("System follows your device's light or dark setting.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Online food discovery", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (settings.discoveryEnabled) "On — searches Open Food Facts and USDA when the offline database has no good match"
                            else "Off — LeanTrack works fully offline",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.discoveryEnabled,
                        onCheckedChange = { enabled -> vm.updateSettings { it.copy(discoveryEnabled = enabled) } },
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("What is sent", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "When discovery is on, only the food name you search for (or a barcode you scan) is sent to Open Food Facts, and the food name to USDA FoodData Central if configured. No name, age, weight, diary, device ID or account is ever transmitted. Background lookups run only when you ask, use WorkManager, back off on failure, and remember “not found” for 30 days so the same query is not repeated.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (pendingDiscovery > 0) {
                            Spacer(Modifier.height(4.dp))
                            Text("$pendingDiscovery lookup${if (pendingDiscovery == 1) "" else "s"} pending", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "USDA FoodData Central key (optional)", subtitle = "Improves brand and generic food coverage when online discovery is used") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (BuildConfig.USDA_API_KEY.isNotBlank()) {
                        InfoBanner(text = "A default USDA API key is built into this build. Your override below takes precedence and is stored only on this device.")
                    } else {
                        Text(
                            "No USDA key is built in. Open Food Facts works without a key. You can paste your own free api.data.gov key below — it is stored on-device and never shared.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextInputField(
                        value = usdaKey,
                        onValueChange = { usdaKey = it.trim().take(64) },
                        label = "USDA API key override",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            vm.updateSettings { it.copy(usdaApiKeyOverride = usdaKey) }
                            keyMessage = if (usdaKey.isBlank()) "USDA key override cleared." else "USDA key saved on this device."
                        }) { Text("Save key") }
                        TextButton(onClick = {
                            usdaKey = ""
                            vm.updateSettings { it.copy(usdaApiKeyOverride = "") }
                            keyMessage = "USDA key override cleared."
                        }) { Text("Clear") }
                    }
                    keyMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                }
            }
        }

        item {
            val total = (seedState as? SeedState.Ready)?.totalFoods
            SectionCard(title = "Food database") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                total != null -> "$total foods available offline"
                                seedState is SeedState.Seeding -> "Preparing your food database…"
                                seedState is SeedState.Error -> "Food database could not be loaded"
                                else -> "Loading food database…"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    manifest?.let { m ->
                        Text(
                            "Dataset version ${m.datasetVersion} · generated ${m.generated.ifBlank { "—" }} · ${m.files.size} data files",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "Built from validated public datasets and transparent recipe calculations. Every food shows its source, source ID, verification date and a confidence level (high, medium or low).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(2.dp))
                    SourceRow("ICMR–NIN Indian Food Composition Tables (IFCT) 2017", "ifct") {
                        runCatching { uriHandler.openUri("https://www.nin.res.in/") }
                    }
                    SourceRow("Indian Nutrient Databank (INDB) 2024", "indb") {
                        runCatching { uriHandler.openUri("https://indb.org.in/") }
                    }
                    SourceRow("USDA FoodData Central — SR Legacy", "usda") {
                        runCatching { uriHandler.openUri("https://fdc.nal.usda.gov/") }
                    }
                    SourceRow("Open Food Facts (ODbL)", "off") {
                        runCatching { uriHandler.openUri("https://world.openfoodfacts.org/") }
                    }
                    SourceRow("LeanTrack curated recipes (calculated from IFCT ingredients)", "lt") {
                        runCatching { uriHandler.openUri("https://github.com/SacVarg/LeanTrack/blob/main/tools/db/README.md") }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Confidence: High = measured composition data from IFCT/USDA or a fully specified recipe; Medium = INDB or curated dishes with reasonable assumptions; Low = crowd-sourced or incomplete labels. Calories and macros are per 100 g or 100 ml. Values are rounded and may differ from your specific brand or recipe.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            var exportMessage by remember { mutableStateOf<String?>(null) }
            val exportLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument(DataExporter.MIME_TYPE)
            ) { uri ->
                if (uri != null) {
                    scope.launch {
                        val result = runCatching {
                            val json = vm.exportBackup()
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(json.toByteArray(Charsets.UTF_8))
                            } ?: error("Could not open the chosen file")
                        }
                        exportMessage = if (result.isSuccess) {
                            "Backup saved. Keep the file somewhere safe — it contains your personal data."
                        } else {
                            "Export failed: ${result.exceptionOrNull()?.message ?: "unknown error"}"
                        }
                    }
                }
            }
            SectionCard(
                title = "Back up your data",
                subtitle = "Export profile, diary, weigh-ins, water and custom foods as a JSON file",
            ) {
                Text(
                    "Choose where to save a readable JSON copy of your LeanTrack data using Android's file picker. Nothing is uploaded. The export never includes your optional USDA API key or scan images, and it is not encrypted — store it securely and delete it when no longer needed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                PrimaryButton(
                    text = "Export data (JSON)",
                    onClick = {
                        exportMessage = null
                        exportLauncher.launch(DataExporter.fileName())
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                exportMessage?.let {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Outlined.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 1.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        item {
            SectionCard(title = "Privacy") {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "No sign-in, no ads, no analytics and no third-party trackers. Your profile, diary, weight history, water log, custom foods and settings are stored in a private local database on this device and are excluded from Android cloud backup. Nutrition labels are read with on-device ML Kit OCR; images are not uploaded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "Deleting the app removes all local data. You can export your own data to a JSON file at any time — it is written only to the location you choose.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item {
            SectionCard(title = "About LeanTrack") {
                Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "LeanTrack is an offline-first fat-loss companion with an Indian and Kerala food database, a transparent calorie and macro plan, adaptive weight-trend feedback, and on-device label scanning. It provides general nutrition information and is not a medical device or a substitute for advice from a qualified health professional.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Formula references: Mifflin & St Jeor (1990) for resting energy; 1 kg body mass ≈ 7,700 kcal; dietary reference intakes for fibre (14 g / 1,000 kcal) and limits for added sugar and saturated fat (<10% of energy).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = { runCatching { uriHandler.openUri("https://github.com/SacVarg/LeanTrack") } },
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.width(16.dp).height(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Source code and data documentation")
                }
            }
        }
    }
}

@Composable
private fun SourceRow(label: String, idPrefix: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "• $label [$idPrefix:*]",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
            Text("Open", style = MaterialTheme.typography.labelSmall)
        }
    }
}
