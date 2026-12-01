package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class GraphicsMode(val targetFps: Int, val drawDistance: Float) {
    BATTERY(targetFps = 30, drawDistance = 120f),
    BALANCED(targetFps = 45, drawDistance = 185f),
    ULTRA(targetFps = 60, drawDistance = 260f);

    companion object {
        fun fromRaw(raw: String?): GraphicsMode =
            entries.firstOrNull { it.name == raw } ?: BALANCED
    }
}

enum class CameraMode {
    CHASE,
    HOOD,
    AERIAL
}

enum class AppLanguage(val code: String, val label: String) {
    EN("en", "EN"),
    ES("es", "ES"),
    FR("fr", "FR"),
    JA("ja", "JA");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: EN
    }
}

data class CarSpec(
    val id: String,
    val displayName: String,
    val tagline: String,
    val maxSpeedKmh: Float,
    val accelForce: Float,
    val driftGrip: Float,
    val nitroBoost: Float,
    val unlockCost: Long,
    val bodyColorRgb: FloatArray,
    val accentColorRgb: FloatArray
) {
    companion object {
        val CATALOG: List<CarSpec> = listOf(
            CarSpec(
                id = "apex_gt",
                displayName = "Apex GT-R",
                tagline = "Balanced street coupe",
                maxSpeedKmh = 245f,
                accelForce = 32f,
                driftGrip = 0.90f,
                nitroBoost = 1.42f,
                unlockCost = 0L,
                bodyColorRgb = floatArrayOf(0.10f, 0.72f, 0.96f),
                accentColorRgb = floatArrayOf(0.0f, 0.95f, 1.0f)
            ),
            CarSpec(
                id = "volt_ev",
                displayName = "Volt X-EV",
                tagline = "Instant electric torque",
                maxSpeedKmh = 268f,
                accelForce = 42f,
                driftGrip = 0.93f,
                nitroBoost = 1.48f,
                unlockCost = 800L,
                bodyColorRgb = floatArrayOf(0.95f, 0.97f, 1.0f),
                accentColorRgb = floatArrayOf(0.0f, 0.92f, 0.55f)
            ),
            CarSpec(
                id = "phantom_rs",
                displayName = "Phantom RS",
                tagline = "Widebody drift machine",
                maxSpeedKmh = 295f,
                accelForce = 46f,
                driftGrip = 0.84f,
                nitroBoost = 1.56f,
                unlockCost = 2200L,
                bodyColorRgb = floatArrayOf(0.95f, 0.24f, 0.38f),
                accentColorRgb = floatArrayOf(1.0f, 0.62f, 0.0f)
            ),
            CarSpec(
                id = "titan_suv",
                displayName = "Titan V12",
                tagline = "Hyper-interceptor flagship",
                maxSpeedKmh = 320f,
                accelForce = 52f,
                driftGrip = 0.89f,
                nitroBoost = 1.65f,
                unlockCost = 4500L,
                bodyColorRgb = floatArrayOf(1.0f, 0.58f, 0.05f),
                accentColorRgb = floatArrayOf(0.0f, 0.90f, 1.0f)
            )
        )

        fun byId(id: String?): CarSpec =
            CATALOG.firstOrNull { it.id == id } ?: CATALOG.first()
    }
}

data class AchievementDef(
    val id: String,
    val title: String,
    val criteriaLabel: String
) {
    companion object {
        val ALL = listOf(
            AchievementDef("first_ignition", "First Ignition", "Clear your first Metro checkpoint"),
            AchievementDef("drift_king", "Drift Architect", "Accumulate 500m of total drift"),
            AchievementDef("speed_demon", "Velocity 220", "Reach 220+ KM/H on Metro streets"),
            AchievementDef("metro_explorer", "District Runner", "Clear 10 urban checkpoints"),
            AchievementDef("cloud_legend", "Apex Legend", "Score 3,000+ pts in a single run")
        )
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    val userId: String = "",
    val driverName: String = "Driver",
    val selectedCarId: String = "apex_gt",
    val credits: Long = 0L,
    val bestScore: Long = 0L,
    val topSpeedKmh: Long = 0L,
    val totalDriftMeters: Long = 0L,
    val totalCheckpoints: Long = 0L,
    val graphicsMode: String = GraphicsMode.BALANCED.name,
    val languageCode: String = AppLanguage.EN.code,
    val unlockedCars: List<String> = listOf("apex_gt"),
    val unlockedAchievements: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LeaderboardEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val driverName: String = "Driver",
    val carId: String = "apex_gt",
    val bestScore: Long = 0L,
    val topSpeedKmh: Long = 0L,
    val totalDriftMeters: Long = 0L,
    val published: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GameSession(
    @DocumentId val id: String = "",
    val hostId: String = "",
    val title: String = "Metro Alpha",
    val district: String = "DOWNTOWN",
    val active: Boolean = true,
    val maxPlayers: Long = 16L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PlayerTelemetry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val driverName: String = "Driver",
    val carId: String = "apex_gt",
    val posX: Double = 0.0,
    val posZ: Double = 0.0,
    val headingRad: Double = 0.0,
    val speedKmh: Double = 0.0,
    val callout: String = "",
    val sessionActive: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
