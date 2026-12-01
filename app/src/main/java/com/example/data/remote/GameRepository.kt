package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.local.ApexDatabase
import com.example.data.local.LocalSaveDao
import com.example.data.local.LocalSaveEntity
import com.example.data.model.AppLanguage
import com.example.data.model.CarSpec
import com.example.data.model.GameSession
import com.example.data.model.GraphicsMode
import com.example.data.model.LeaderboardEntry
import com.example.data.model.PlayerTelemetry
import com.example.data.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class GameRepository(
    private val db: FirebaseFirestore,
    private val localDao: LocalSaveDao,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        localDao = ApexDatabase.getInstance(context.applicationContext).localSaveDao()
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    fun observeLocalSave(userId: String): Flow<LocalSaveEntity?> =
        localDao.observeSave(userId)

    suspend fun getLocalSaveOnce(userId: String): LocalSaveEntity? =
        localDao.getSaveOnce(userId)

    suspend fun saveLocalProgress(entity: LocalSaveEntity) {
        localDao.upsertSave(entity)
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Session UID mismatch" }
        val docRef = db.collection("users").document(uid)
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        UserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, docRef.path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureUserProfile(defaultName: String, initialLang: String): Result<UserProfile> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Unauthenticated"))
        val docPath = "users/$uid"
        return try {
            val docRef = db.collection("users").document(uid)
            val snap = docRef.get().await()
            if (snap.exists()) {
                val existing = snap.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: UserProfile(userId = uid)
                cacheProfileLocally(existing, pendingRuns = 0)
                Result.success(existing)
            } else {
                val cleanName = defaultName.trim().take(32).ifBlank { "ApexDriver" }
                val cleanLang = AppLanguage.fromCode(initialLang).code
                val payload = mapOf(
                    "userId" to uid,
                    "driverName" to cleanName,
                    "selectedCarId" to "apex_gt",
                    "credits" to 500L,
                    "bestScore" to 0L,
                    "topSpeedKmh" to 0L,
                    "totalDriftMeters" to 0L,
                    "totalCheckpoints" to 0L,
                    "graphicsMode" to GraphicsMode.BALANCED.name,
                    "languageCode" to cleanLang,
                    "unlockedCars" to listOf("apex_gt"),
                    "unlockedAchievements" to emptyList<String>(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
                val created = UserProfile(
                    userId = uid,
                    driverName = cleanName,
                    credits = 500L,
                    languageCode = cleanLang
                )
                cacheProfileLocally(created, pendingRuns = 0)
                Result.success(created)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun cacheProfileLocally(profile: UserProfile, pendingRuns: Int) {
        localDao.upsertSave(
            LocalSaveEntity(
                userId = profile.userId,
                driverName = profile.driverName,
                selectedCarId = profile.selectedCarId,
                credits = profile.credits,
                bestScore = profile.bestScore,
                topSpeedKmh = profile.topSpeedKmh,
                totalDriftMeters = profile.totalDriftMeters,
                totalCheckpoints = profile.totalCheckpoints,
                graphicsMode = profile.graphicsMode,
                languageCode = profile.languageCode,
                unlockedCarsCsv = profile.unlockedCars.joinToString(","),
                unlockedAchievementsCsv = profile.unlockedAchievements.joinToString(","),
                pendingSyncRuns = pendingRuns,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun syncProfileToCloud(profile: UserProfile): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            check(uid == profile.userId) { "Cross-user profile write blocked" }
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path

            val cleanName = profile.driverName.trim().take(32).ifBlank { "Driver" }
            val cleanCar = CarSpec.byId(profile.selectedCarId).id
            val cleanMode = GraphicsMode.fromRaw(profile.graphicsMode).name
            val cleanLang = AppLanguage.fromCode(profile.languageCode).code
            val cleanCars = profile.unlockedCars.distinct().take(10).ifEmpty { listOf("apex_gt") }
            val cleanAchievements = profile.unlockedAchievements.distinct().take(20)

            val snap = docRef.get().await()
            if (snap.exists()) {
                docRef.update(
                    mapOf(
                        "driverName" to cleanName,
                        "selectedCarId" to cleanCar,
                        "credits" to profile.credits.coerceIn(0L, 100_000_000L),
                        "bestScore" to profile.bestScore.coerceIn(0L, 100_000_000L),
                        "topSpeedKmh" to profile.topSpeedKmh.coerceIn(0L, 500L),
                        "totalDriftMeters" to profile.totalDriftMeters.coerceIn(0L, 100_000_000L),
                        "totalCheckpoints" to profile.totalCheckpoints.coerceIn(0L, 1_000_000L),
                        "graphicsMode" to cleanMode,
                        "languageCode" to cleanLang,
                        "unlockedCars" to cleanCars,
                        "unlockedAchievements" to cleanAchievements,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "driverName" to cleanName,
                        "selectedCarId" to cleanCar,
                        "credits" to profile.credits.coerceIn(0L, 100_000_000L),
                        "bestScore" to profile.bestScore.coerceIn(0L, 100_000_000L),
                        "topSpeedKmh" to profile.topSpeedKmh.coerceIn(0L, 500L),
                        "totalDriftMeters" to profile.totalDriftMeters.coerceIn(0L, 100_000_000L),
                        "totalCheckpoints" to profile.totalCheckpoints.coerceIn(0L, 1_000_000L),
                        "graphicsMode" to cleanMode,
                        "languageCode" to cleanLang,
                        "unlockedCars" to cleanCars,
                        "unlockedAchievements" to cleanAchievements,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            cacheProfileLocally(profile.copy(driverName = cleanName), pendingRuns = 0)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeLeaderboard(): Flow<List<LeaderboardEntry>> = flow {
        requireUserId()
        val path = "leaderboards"
        emitAll(
            db.collection(path)
                .whereEqualTo("published", true)
                .limit(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        LeaderboardEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.bestScore }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser != null) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun publishLeaderboardEntry(profile: UserProfile): Result<Unit> {
        var docPath = "leaderboards/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("leaderboards").document(uid)
            docPath = docRef.path
            val cleanName = profile.driverName.trim().take(32).ifBlank { "Driver" }
            val cleanCar = CarSpec.byId(profile.selectedCarId).id
            val snap = docRef.get().await()
            if (snap.exists()) {
                val existingBest = snap.getLong("bestScore") ?: 0L
                val existingSpeed = snap.getLong("topSpeedKmh") ?: 0L
                val existingDrift = snap.getLong("totalDriftMeters") ?: 0L
                docRef.update(
                    mapOf(
                        "driverName" to cleanName,
                        "carId" to cleanCar,
                        "bestScore" to maxOf(existingBest, profile.bestScore).coerceIn(0L, 100_000_000L),
                        "topSpeedKmh" to maxOf(existingSpeed, profile.topSpeedKmh).coerceIn(0L, 500L),
                        "totalDriftMeters" to maxOf(existingDrift, profile.totalDriftMeters).coerceIn(0L, 100_000_000L),
                        "published" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "driverName" to cleanName,
                        "carId" to cleanCar,
                        "bestScore" to profile.bestScore.coerceIn(0L, 100_000_000L),
                        "topSpeedKmh" to profile.topSpeedKmh.coerceIn(0L, 500L),
                        "totalDriftMeters" to profile.totalDriftMeters.coerceIn(0L, 100_000_000L),
                        "published" to true,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    fun observeActiveSessions(): Flow<List<GameSession>> = flow {
        requireUserId()
        val path = "sessions"
        emitAll(
            db.collection(path)
                .whereEqualTo("active", true)
                .limit(20)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        GameSession::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser != null) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeSessionPlayers(sessionId: String): Flow<List<PlayerTelemetry>> = flow {
        requireUserId()
        val path = "sessions/$sessionId/players"
        emitAll(
            db.collection("sessions").document(sessionId)
                .collection("players")
                .whereEqualTo("sessionActive", true)
                .limit(16)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        PlayerTelemetry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser != null) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun joinOrCreateSession(
        sessionId: String,
        title: String,
        district: String,
        profile: UserProfile,
        posX: Double,
        posZ: Double,
        headingRad: Double
    ): Result<Unit> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Unauthenticated"))
        val sessionRef = db.collection("sessions").document(sessionId)
        val playerRef = sessionRef.collection("players").document(uid)
        return try {
            val sessionSnap = sessionRef.get().await()
            if (!sessionSnap.exists()) {
                sessionRef.set(
                    mapOf(
                        "hostId" to uid,
                        "title" to title.take(40),
                        "district" to district,
                        "active" to true,
                        "maxPlayers" to 16L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val cleanName = profile.driverName.trim().take(32).ifBlank { "Driver" }
            val cleanCar = CarSpec.byId(profile.selectedCarId).id
            val playerSnap = playerRef.get().await()
            if (playerSnap.exists()) {
                playerRef.update(
                    mapOf(
                        "driverName" to cleanName,
                        "carId" to cleanCar,
                        "posX" to posX.coerceIn(-1999.0, 1999.0),
                        "posZ" to posZ.coerceIn(-1999.0, 1999.0),
                        "headingRad" to headingRad.coerceIn(-9.9, 9.9),
                        "speedKmh" to 0.0,
                        "callout" to "",
                        "sessionActive" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                playerRef.set(
                    mapOf(
                        "userId" to uid,
                        "driverName" to cleanName,
                        "carId" to cleanCar,
                        "posX" to posX.coerceIn(-1999.0, 1999.0),
                        "posZ" to posZ.coerceIn(-1999.0, 1999.0),
                        "headingRad" to headingRad.coerceIn(-9.9, 9.9),
                        "speedKmh" to 0.0,
                        "callout" to "",
                        "sessionActive" to true,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, playerRef.path)
            Result.failure(e)
        }
    }

    suspend fun updatePlayerTelemetry(
        sessionId: String,
        driverName: String,
        carId: String,
        posX: Double,
        posZ: Double,
        headingRad: Double,
        speedKmh: Double,
        callout: String
    ): Result<Unit> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Unauthenticated"))
        val playerRef = db.collection("sessions").document(sessionId)
            .collection("players").document(uid)
        return try {
            playerRef.update(
                mapOf(
                    "driverName" to driverName.trim().take(32).ifBlank { "Driver" },
                    "carId" to CarSpec.byId(carId).id,
                    "posX" to posX.coerceIn(-1999.0, 1999.0),
                    "posZ" to posZ.coerceIn(-1999.0, 1999.0),
                    "headingRad" to headingRad.coerceIn(-9.9, 9.9),
                    "speedKmh" to speedKmh.coerceIn(0.0, 500.0),
                    "callout" to callout.take(40),
                    "sessionActive" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, playerRef.path)
            Result.failure(e)
        }
    }

    suspend fun leaveSession(sessionId: String) {
        val uid = auth.currentUser?.uid ?: return
        withContext(NonCancellable) {
            val playerRef = db.collection("sessions").document(sessionId)
                .collection("players").document(uid)
            try {
                playerRef.delete().await()
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.DELETE, playerRef.path)
            }
        }
    }
}
