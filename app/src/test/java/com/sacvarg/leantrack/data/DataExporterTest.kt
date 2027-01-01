package com.sacvarg.leantrack.data

import com.sacvarg.leantrack.core.model.DiaryEntry
import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.MealType
import com.sacvarg.leantrack.core.model.Nutrition
import com.sacvarg.leantrack.core.model.ServingSize
import com.sacvarg.leantrack.core.model.Sex
import com.sacvarg.leantrack.core.model.ThemeMode
import com.sacvarg.leantrack.core.model.UserProfile
import com.sacvarg.leantrack.core.model.WeightPoint
import com.sacvarg.leantrack.data.export.BackupFile
import com.sacvarg.leantrack.data.export.BackupSnapshot
import com.sacvarg.leantrack.data.export.DataExporter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DataExporterTest {

    private val day1 = LocalDate.of(2027, 1, 1).toEpochDay()
    private val day2 = LocalDate.of(2027, 1, 2).toEpochDay()

    private val snapshot = BackupSnapshot(
        appVersion = "1.1.0",
        exportedAtMillis = 1_800_000_000_000L,
        profile = UserProfile(
            name = "Asha",
            sex = Sex.FEMALE,
            age = 34,
            heightCm = 162.0,
            weightKg = 70.2,
            targetWeightKg = 63.0,
            calorieAdjustment = -100,
        ),
        diary = listOf(
            DiaryEntry(
                id = 2, dateEpochDay = day2, meal = MealType.DINNER, foodId = "lt:appam", foodName = "Appam",
                brand = null, quantityGrams = 120.0, servingLabel = "1 appam", servingCount = 1.0, basis = "per_100g",
                nutrition = Nutrition(caloriesKcal = 120.456, proteinG = 2.5, carbsG = 26.0, fatG = 0.8, fiberG = 1.2),
            ),
            DiaryEntry(
                id = 1, dateEpochDay = day1, meal = MealType.BREAKFAST, foodId = "lt:idli", foodName = "Idli",
                brand = null, quantityGrams = 150.0, servingLabel = "3 idli", servingCount = 3.0, basis = "per_100g",
                nutrition = Nutrition(caloriesKcal = 117.0, proteinG = 4.0, carbsG = 24.0, fatG = 0.4, sodiumMg = 150.0),
            ),
        ),
        weights = listOf(WeightPoint(day2, 70.2), WeightPoint(day1, 70.6)),
        water = listOf(day2 to 1500, day1 to 0, day2 + 1 to 250),
        customFoods = listOf(
            Food(
                id = "custom:1", name = "Amma's Puttu", category = "breakfast_tiffin", cuisine = "custom",
                nutrition = Nutrition(caloriesKcal = 150.0, proteinG = 3.0, carbsG = 32.0, fatG = 1.0, fiberG = 2.5),
                servingSizes = listOf(ServingSize("1 cup", 120.0), ServingSize("100 g", 100.0)),
                source = "User-entered custom food", brand = "Home", barcode = null,
            ),
        ),
        themeMode = ThemeMode.DARK,
        discoveryEnabled = false,
    )

    private fun parse(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    @Test
    fun exportIsValidPrettyJsonWithAllUserData() {
        val json = DataExporter.toJson(snapshot)
        assertTrue("expected pretty printed JSON", json.contains("\n"))
        val root = parse(json)

        assertEquals(BackupFile.FORMAT, root["format"]!!.jsonPrimitive.content)
        assertEquals(BackupFile.SCHEMA_VERSION, root["schemaVersion"]!!.jsonPrimitive.int)
        assertEquals("1.1.0", root["appVersion"]!!.jsonPrimitive.content)
        assertEquals("2027-01-15T08:00:00Z", root["exportedAt"]!!.jsonPrimitive.content)

        val profile = root["profile"]!!.jsonObject
        assertEquals("Asha", profile["name"]!!.jsonPrimitive.content)
        assertEquals("FEMALE", profile["sex"]!!.jsonPrimitive.content)
        assertEquals(70.2, profile["weightKg"]!!.jsonPrimitive.double, 0.0001)
        assertEquals(-100, profile["calorieAdjustment"]!!.jsonPrimitive.int)

        // Diary is ordered by date and rounded to 2 decimals; nulls are omitted.
        val diary = root["diary"]!!.jsonArray
        assertEquals(2, diary.size)
        val first = diary[0].jsonObject
        assertEquals("2027-01-01", first["date"]!!.jsonPrimitive.content)
        assertEquals("breakfast", first["meal"]!!.jsonPrimitive.content)
        assertEquals("Idli", first["foodName"]!!.jsonPrimitive.content)
        assertEquals(150.0, first["quantityGrams"]!!.jsonPrimitive.double, 0.0001)
        assertEquals(150.0, first["sodiumMg"]!!.jsonPrimitive.double, 0.0001)
        assertFalse("null fields should be omitted", first.containsKey("brand"))
        assertFalse("null fields should be omitted", first.containsKey("saturatedFatG"))
        val second = diary[1].jsonObject
        assertEquals("Appam", second["foodName"]!!.jsonPrimitive.content)
        assertEquals(120.46, second["caloriesKcal"]!!.jsonPrimitive.double, 0.0001)

        // Weights sorted ascending.
        val weights = root["weights"]!!.jsonArray
        assertEquals(2, weights.size)
        assertEquals("2027-01-01", weights[0].jsonObject["date"]!!.jsonPrimitive.content)
        assertEquals(70.6, weights[0].jsonObject["weightKg"]!!.jsonPrimitive.double, 0.0001)
        assertEquals("2027-01-02", weights[1].jsonObject["date"]!!.jsonPrimitive.content)

        // Zero-water days are skipped and remaining rows sorted by date.
        val water = root["water"]!!.jsonArray
        assertEquals(2, water.size)
        assertEquals("2027-01-02", water[0].jsonObject["date"]!!.jsonPrimitive.content)
        assertEquals(1500, water[0].jsonObject["ml"]!!.jsonPrimitive.int)
        assertEquals("2027-01-03", water[1].jsonObject["date"]!!.jsonPrimitive.content)
        assertEquals(250, water[1].jsonObject["ml"]!!.jsonPrimitive.int)

        // Custom foods include serving sizes and source.
        val foods = root["customFoods"]!!.jsonArray
        assertEquals(1, foods.size)
        val food = foods[0].jsonObject
        assertEquals("Amma's Puttu", food["name"]!!.jsonPrimitive.content)
        assertEquals("Home", food["brand"]!!.jsonPrimitive.content)
        val servings = food["servingSizes"] as JsonArray
        assertEquals(2, servings.size)
        assertEquals(120.0, servings[0].jsonObject["grams"]!!.jsonPrimitive.double, 0.0001)

        // Preferences exclude the USDA API key; theme is lower-cased.
        val prefs = root["preferences"]!!.jsonObject
        assertEquals("dark", prefs["themeMode"]!!.jsonPrimitive.content)
        assertFalse(prefs["discoveryEnabled"]!!.jsonPrimitive.boolean)
        assertEquals(2, prefs.size)
        assertFalse(json.contains("usda", ignoreCase = true))
        assertFalse(json.contains("apiKey", ignoreCase = true))
    }

    @Test
    fun emptyDataStillProducesValidBackup() {
        val empty = snapshot.copy(diary = emptyList(), weights = emptyList(), water = emptyList(), customFoods = emptyList(), themeMode = ThemeMode.SYSTEM, discoveryEnabled = true)
        val json = DataExporter.toJson(empty)
        val root = parse(json)
        assertEquals(0, root["diary"]!!.jsonArray.size)
        assertEquals(0, root["weights"]!!.jsonArray.size)
        assertEquals(0, root["water"]!!.jsonArray.size)
        assertEquals(0, root["customFoods"]!!.jsonArray.size)
        assertEquals("system", root["preferences"]!!.jsonObject["themeMode"]!!.jsonPrimitive.content)
        assertTrue(root["preferences"]!!.jsonObject["discoveryEnabled"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun fileNameIsDateStampedJson() {
        assertEquals("leantrack-backup-2027-01-01.json", DataExporter.fileName(LocalDate.of(2027, 1, 1)))
        assertEquals("application/json", DataExporter.MIME_TYPE)
        assertTrue(DataExporter.fileName().matches(Regex("leantrack-backup-\\d{4}-\\d{2}-\\d{2}\\.json")))
    }
}
