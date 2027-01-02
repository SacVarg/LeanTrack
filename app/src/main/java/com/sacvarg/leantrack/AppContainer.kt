package com.sacvarg.leantrack

import android.app.Application
import android.graphics.Bitmap
import com.sacvarg.leantrack.data.db.FtsIndex
import com.sacvarg.leantrack.data.db.LeanTrackDatabase
import com.sacvarg.leantrack.data.db.toDomain
import com.sacvarg.leantrack.data.export.BackupSnapshot
import com.sacvarg.leantrack.data.export.DataExporter
import com.sacvarg.leantrack.data.prefs.UserPreferences
import com.sacvarg.leantrack.data.remote.DiscoveryService
import com.sacvarg.leantrack.data.remote.OpenFoodFactsProvider
import com.sacvarg.leantrack.data.remote.UsdaFoodDataProvider
import com.sacvarg.leantrack.data.repository.DiaryRepository
import com.sacvarg.leantrack.data.repository.DiscoveryProcessor
import com.sacvarg.leantrack.data.repository.DiscoveryRepository
import com.sacvarg.leantrack.data.repository.FoodRepository
import com.sacvarg.leantrack.data.repository.ProgressRepository
import com.sacvarg.leantrack.data.seed.FoodAssetSeeder
import com.sacvarg.leantrack.data.work.DiscoveryScheduler
import com.sacvarg.leantrack.scanner.LabelScanDiagnostics
import com.sacvarg.leantrack.scanner.ParsedLabel
import com.sacvarg.leantrack.search.FoodSearchEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Scratch state for the in-progress scan flow (camera/gallery bitmap → crop → OCR → review). */
class ScanSession {
    var capturedBitmap: Bitmap? = null
    var croppedBitmap: Bitmap? = null
    var ocrText: String = ""
    var parsedLabel: ParsedLabel? = null
    var scanDiagnostics: LabelScanDiagnostics? = null
    var lastBarcode: String? = null

    /** Result handed from the scan flow to the standalone Food Calorie Calculator. */
    var calculatorLabel: ParsedLabel? = null
    var calculatorBitmap: Bitmap? = null
    var calculatorText: String = ""
    var calculatorManual: Boolean = false

    fun clear() {
        capturedBitmap = null
        croppedBitmap = null
        ocrText = ""
        parsedLabel = null
        scanDiagnostics = null
        lastBarcode = null
    }

    fun clearCalculator() {
        calculatorLabel = null
        calculatorBitmap = null
        calculatorText = ""
        calculatorManual = false
        scanDiagnostics = null
    }
}

/**
 * Manual dependency injection container (no Hilt): one instance per Application, created lazily
 * and owned by [LeanTrackApp]. Everything is local-first; network providers are only used by the
 * opt-in discovery worker and the barcode/label scanner flows.
 */
class AppContainer(private val app: Application) {
    val database: LeanTrackDatabase = LeanTrackDatabase.create(app)
    val ftsIndex: FtsIndex = FtsIndex(database)
    val prefs: UserPreferences = UserPreferences(app)
    val seeder: FoodAssetSeeder = FoodAssetSeeder(app, database)
    val searchEngine: FoodSearchEngine = FoodSearchEngine()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    val discoveryService: DiscoveryService = DiscoveryService(
        listOf(
            OpenFoodFactsProvider(httpClient),
            UsdaFoodDataProvider(httpClient, apiKeyProvider = {
                prefs.usdaApiKeyOverride().ifBlank { BuildConfig.USDA_API_KEY }
            }),
        )
    )

    val foodRepository: FoodRepository = FoodRepository(database, seeder, ftsIndex, searchEngine)
    val discoveryScheduler: DiscoveryScheduler = DiscoveryScheduler(app)
    val discoveryRepository: DiscoveryRepository = DiscoveryRepository(database, prefs, discoveryScheduler, discoveryService)
    val discoveryProcessor: DiscoveryProcessor = DiscoveryProcessor(database.discoveryDao(), foodRepository, discoveryService, prefs)
    val diaryRepository: DiaryRepository = DiaryRepository(database, foodRepository)
    val progressRepository: ProgressRepository = ProgressRepository(database)
    val scanSession: ScanSession = ScanSession()

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        appScope.launch { foodRepository.ensureSeeded() }
    }

    /**
     * Reads all user-owned data from Room and DataStore and serialises it as a JSON backup.
     * The optional USDA API key and scan images are intentionally excluded.
     */
    suspend fun exportBackupJson(): String {
        val settings = prefs.getSettings()
        val snapshot = BackupSnapshot(
            appVersion = BuildConfig.VERSION_NAME,
            exportedAtMillis = System.currentTimeMillis(),
            profile = prefs.getProfile(),
            diary = diaryRepository.observeAllEntries().first(),
            weights = progressRepository.getWeights(),
            water = database.waterDao().getAll().map { it.dateEpochDay to it.ml },
            customFoods = database.foodDao().getCustomFoods().map { it.toDomain() },
            themeMode = settings.themeMode,
            discoveryEnabled = settings.discoveryEnabled,
        )
        return DataExporter.toJson(snapshot)
    }
}
