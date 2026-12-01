package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.LocalSaveEntity
import com.example.data.model.AchievementDef
import com.example.data.model.AppLanguage
import com.example.data.model.CameraMode
import com.example.data.model.CarSpec
import com.example.data.model.GameSession
import com.example.data.model.GraphicsMode
import com.example.data.model.LeaderboardEntry
import com.example.data.model.PlayerTelemetry
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.remote.GameRepository
import com.example.engine.PhysicsSnapshot
import com.example.engine.RemoteCarState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class GameViewModel(
    private val repository: GameRepository,
    private val currentUserId: String,
    private val initialDriverName: String,
    private val initialLanguageCode: String
) : ViewModel() {

    private val _profile = MutableStateFlow<UiState<UserProfile>>(UiState.Loading)
    val profile: StateFlow<UiState<UserProfile>> = _profile.asStateFlow()

    private val _physics = MutableStateFlow(PhysicsSnapshot())
    val physics: StateFlow<PhysicsSnapshot> = _physics.asStateFlow()

    private val _fps = MutableStateFlow(60)
    val fps: StateFlow<Int> = _fps.asStateFlow()

    private val _cameraMode = MutableStateFlow(CameraMode.CHASE)
    val cameraMode: StateFlow<CameraMode> = _cameraMode.asStateFlow()

    private val _offlineMode = MutableStateFlow(false)
    val offlineMode: StateFlow<Boolean> = _offlineMode.asStateFlow()

    private val _pendingSyncRuns = MutableStateFlow(0)
    val pendingSyncRuns: StateFlow<Int> = _pendingSyncRuns.asStateFlow()

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _unlockedAchievementBanner = MutableStateFlow<AchievementDef?>(null)
    val unlockedAchievementBanner: StateFlow<AchievementDef?> = _unlockedAchievementBanner.asStateFlow()

    val leaderboard: StateFlow<UiState<List<LeaderboardEntry>>> = repository.observeLeaderboard()
        .map<List<LeaderboardEntry>, UiState<List<LeaderboardEntry>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing leaderboard", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load leaderboard"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val sessions: StateFlow<UiState<List<GameSession>>> = repository.observeActiveSessions()
        .map<List<GameSession>, UiState<List<GameSession>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing sessions", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load sessions"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val remotePlayers: StateFlow<List<PlayerTelemetry>> = _activeSessionId
        .flatMapLatest { sessionId ->
            if (sessionId == null) {
                flowOf(emptyList())
            } else {
                repository.observeSessionPlayers(sessionId)
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        Log.w(TAG, "Error observing session players", firestoreError ?: error)
                        emit(emptyList())
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    private var lastAppliedScore = 0L
    private var lastAppliedDrift = 0L
    private var lastAppliedCheckpoints = 0L
    private var lastAppliedCredits = 0L
    private var lastCloudSyncMs = 0L
    private var lastTelemetryPushMs = 0L
    private var activeCallout = ""
    private var calloutExpiresMs = 0L

    init {
        loadInitialProfile()
        observeCloudProfile()
    }

    private fun loadInitialProfile() {
        viewModelScope.launch {
            val local = repository.getLocalSaveOnce(currentUserId)
            if (local != null) {
                _pendingSyncRuns.value = local.pendingSyncRuns
                _profile.value = UiState.Success(local.toUserProfile())
            }
            val ensured = repository.ensureUserProfile(initialDriverName, initialLanguageCode)
            ensured.onSuccess { cloud ->
                if (local != null && local.pendingSyncRuns > 0) {
                    val merged = mergeProfiles(cloud, local.toUserProfile())
                    _profile.value = UiState.Success(merged)
                    syncProfileAndLeaderboard(merged)
                } else {
                    _profile.value = UiState.Success(cloud)
                }
            }.onFailure { err ->
                if (_profile.value !is UiState.Success) {
                    val fallback = UserProfile(
                        userId = currentUserId,
                        driverName = initialDriverName.take(32).ifBlank { "ApexDriver" },
                        credits = 500L,
                        languageCode = initialLanguageCode
                    )
                    repository.cacheProfileLocally(fallback, pendingRuns = 1)
                    _pendingSyncRuns.value = 1
                    _offlineMode.value = true
                    _profile.value = UiState.Success(fallback)
                    Log.w(TAG, "Running from offline profile cache: ${err.message}")
                }
            }
        }
    }

    private fun observeCloudProfile() {
        viewModelScope.launch {
            repository.observeUserProfile(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Profile listener error", firestoreError ?: error)
                }
                .collect { cloud ->
                    if (cloud != null && _pendingSyncRuns.value == 0) {
                        _profile.value = UiState.Success(cloud)
                        repository.cacheProfileLocally(cloud, pendingRuns = 0)
                    }
                }
        }
    }

    fun onTelemetrySample(snap: PhysicsSnapshot, currentFps: Int) {
        _physics.value = snap
        _fps.value = currentFps

        val currentProfile = (_profile.value as? UiState.Success)?.data ?: return
        val deltaDrift = (snap.runDriftMeters - lastAppliedDrift).coerceAtLeast(0L)
        val deltaCp = (snap.runCheckpoints - lastAppliedCheckpoints).coerceAtLeast(0L)
        val deltaCredits = (snap.earnedCredits - lastAppliedCredits).coerceAtLeast(0L)
        val speedInt = snap.speedKmh.toLong()

        val scoreImproved = snap.runScore > currentProfile.bestScore
        val speedImproved = speedInt > currentProfile.topSpeedKmh
        val hasNewStats = deltaDrift > 0L || deltaCp > 0L || deltaCredits > 0L || scoreImproved || speedImproved

        if (hasNewStats) {
            lastAppliedScore = snap.runScore
            lastAppliedDrift = snap.runDriftMeters
            lastAppliedCheckpoints = snap.runCheckpoints
            lastAppliedCredits = snap.earnedCredits

            val newDriftTotal = currentProfile.totalDriftMeters + deltaDrift
            val newCpTotal = currentProfile.totalCheckpoints + deltaCp
            val newBestScore = maxOf(currentProfile.bestScore, snap.runScore)
            val newTopSpeed = maxOf(currentProfile.topSpeedKmh, speedInt)
            val newCredits = currentProfile.credits + deltaCredits

            val updatedAchievements = currentProfile.unlockedAchievements.toMutableList()
            var newlyUnlocked: AchievementDef? = null
            fun grant(id: String) {
                if (id !in updatedAchievements) {
                    updatedAchievements.add(id)
                    newlyUnlocked = AchievementDef.ALL.firstOrNull { it.id == id }
                }
            }
            if (newCpTotal >= 1) grant("first_ignition")
            if (newDriftTotal >= 500) grant("drift_king")
            if (newTopSpeed >= 220) grant("speed_demon")
            if (newCpTotal >= 10) grant("metro_explorer")
            if (newBestScore >= 3000) grant("cloud_legend")

            if (newlyUnlocked != null) {
                _unlockedAchievementBanner.value = newlyUnlocked
            }

            val updated = currentProfile.copy(
                credits = newCredits,
                bestScore = newBestScore,
                topSpeedKmh = newTopSpeed,
                totalDriftMeters = newDriftTotal,
                totalCheckpoints = newCpTotal,
                unlockedAchievements = updatedAchievements
            )
            _profile.value = UiState.Success(updated)

            val now = System.currentTimeMillis()
            val shouldSyncCloud = !_offlineMode.value &&
                (deltaCp > 0L || newlyUnlocked != null || now - lastCloudSyncMs > 5000L)
            if (shouldSyncCloud) {
                lastCloudSyncMs = now
                viewModelScope.launch { syncProfileAndLeaderboard(updated) }
            } else if (deltaCp > 0L || now - lastCloudSyncMs > 3000L) {
                lastCloudSyncMs = now
                val nextPending = _pendingSyncRuns.value + 1
                _pendingSyncRuns.value = nextPending
                viewModelScope.launch { repository.cacheProfileLocally(updated, nextPending) }
            }
        }

        val sessionId = _activeSessionId.value
        val now = System.currentTimeMillis()
        if (sessionId != null && !_offlineMode.value && now - lastTelemetryPushMs >= 350L) {
            lastTelemetryPushMs = now
            if (now > calloutExpiresMs) activeCallout = ""
            viewModelScope.launch {
                repository.updatePlayerTelemetry(
                    sessionId = sessionId,
                    driverName = currentProfile.driverName,
                    carId = currentProfile.selectedCarId,
                    posX = snap.posX.toDouble(),
                    posZ = snap.posZ.toDouble(),
                    headingRad = snap.headingRad.toDouble(),
                    speedKmh = snap.speedKmh.toDouble(),
                    callout = activeCallout
                )
            }
        }
    }

    fun selectOrUnlockCar(car: CarSpec) {
        val current = (_profile.value as? UiState.Success)?.data ?: return
        val updated = if (car.id in current.unlockedCars) {
            current.copy(selectedCarId = car.id)
        } else if (current.credits >= car.unlockCost) {
            current.copy(
                credits = current.credits - car.unlockCost,
                selectedCarId = car.id,
                unlockedCars = current.unlockedCars + car.id
            )
        } else {
            return
        }
        persistChange(updated)
    }

    fun setGraphicsMode(mode: GraphicsMode) {
        val current = (_profile.value as? UiState.Success)?.data ?: return
        persistChange(current.copy(graphicsMode = mode.name))
    }

    fun setLanguage(language: AppLanguage) {
        val current = (_profile.value as? UiState.Success)?.data ?: return
        persistChange(current.copy(languageCode = language.code))
    }

    fun updateDriverName(newName: String) {
        val clean = newName.trim().take(32)
        if (clean.isEmpty()) return
        val current = (_profile.value as? UiState.Success)?.data ?: return
        persistChange(current.copy(driverName = clean))
    }

    fun cycleCameraMode() {
        val modes = CameraMode.entries
        _cameraMode.value = modes[(_cameraMode.value.ordinal + 1) % modes.size]
    }

    fun setOfflineMode(enabled: Boolean) {
        _offlineMode.value = enabled
        if (!enabled) {
            syncNow()
        }
    }

    fun dismissAchievementBanner() {
        _unlockedAchievementBanner.value = null
    }

    fun dismissStatusBanner() {
        _statusBanner.value = null
    }

    fun syncNow() {
        val current = (_profile.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            _offlineMode.value = false
            syncProfileAndLeaderboard(current)
        }
    }

    fun joinDistrict(sessionId: String, title: String, district: String) {
        val current = (_profile.value as? UiState.Success)?.data ?: return
        val snap = _physics.value
        viewModelScope.launch {
            val prev = _activeSessionId.value
            if (prev != null && prev != sessionId) {
                repository.leaveSession(prev)
            }
            val result = repository.joinOrCreateSession(
                sessionId = sessionId,
                title = title,
                district = district,
                profile = current,
                posX = snap.posX.toDouble(),
                posZ = snap.posZ.toDouble(),
                headingRad = snap.headingRad.toDouble()
            )
            result.onSuccess {
                _activeSessionId.value = sessionId
                _offlineMode.value = false
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Unable to join district"
            }
        }
    }

    fun leaveDistrict() {
        val active = _activeSessionId.value ?: return
        _activeSessionId.value = null
        viewModelScope.launch { repository.leaveSession(active) }
    }

    fun sendRadioCallout(message: String) {
        val sessionId = _activeSessionId.value ?: return
        val current = (_profile.value as? UiState.Success)?.data ?: return
        val snap = _physics.value
        activeCallout = message.take(40)
        calloutExpiresMs = System.currentTimeMillis() + 5000L
        viewModelScope.launch {
            repository.updatePlayerTelemetry(
                sessionId = sessionId,
                driverName = current.driverName,
                carId = current.selectedCarId,
                posX = snap.posX.toDouble(),
                posZ = snap.posZ.toDouble(),
                headingRad = snap.headingRad.toDouble(),
                speedKmh = snap.speedKmh.toDouble(),
                callout = activeCallout
            )
        }
    }

    fun remoteCarStates(): List<RemoteCarState> =
        remotePlayers.value
            .filter { it.userId != currentUserId }
            .map {
                RemoteCarState(
                    userId = it.userId,
                    driverName = it.driverName,
                    carId = it.carId,
                    posX = it.posX.toFloat(),
                    posZ = it.posZ.toFloat(),
                    headingRad = it.headingRad.toFloat(),
                    speedKmh = it.speedKmh.toFloat(),
                    callout = it.callout
                )
            }

    suspend fun cleanupBeforeSignOut() {
        val active = _activeSessionId.value
        _activeSessionId.value = null
        if (active != null) {
            withContext(NonCancellable) {
                repository.leaveSession(active)
            }
        }
    }

    private fun persistChange(updated: UserProfile) {
        _profile.value = UiState.Success(updated)
        viewModelScope.launch {
            if (_offlineMode.value) {
                val nextPending = _pendingSyncRuns.value + 1
                _pendingSyncRuns.value = nextPending
                repository.cacheProfileLocally(updated, nextPending)
            } else {
                syncProfileAndLeaderboard(updated)
            }
        }
    }

    private suspend fun syncProfileAndLeaderboard(profile: UserProfile) {
        val res = repository.syncProfileToCloud(profile)
        if (res.isSuccess) {
            _pendingSyncRuns.value = 0
            repository.publishLeaderboardEntry(profile)
        } else {
            val nextPending = (_pendingSyncRuns.value + 1).coerceAtLeast(1)
            _pendingSyncRuns.value = nextPending
            repository.cacheProfileLocally(profile, nextPending)
        }
    }

    private fun mergeProfiles(cloud: UserProfile, local: UserProfile): UserProfile {
        return cloud.copy(
            driverName = local.driverName,
            selectedCarId = local.selectedCarId,
            credits = maxOf(cloud.credits, local.credits),
            bestScore = maxOf(cloud.bestScore, local.bestScore),
            topSpeedKmh = maxOf(cloud.topSpeedKmh, local.topSpeedKmh),
            totalDriftMeters = maxOf(cloud.totalDriftMeters, local.totalDriftMeters),
            totalCheckpoints = maxOf(cloud.totalCheckpoints, local.totalCheckpoints),
            graphicsMode = local.graphicsMode,
            languageCode = local.languageCode,
            unlockedCars = (cloud.unlockedCars + local.unlockedCars).distinct(),
            unlockedAchievements = (cloud.unlockedAchievements + local.unlockedAchievements).distinct()
        )
    }

    private fun LocalSaveEntity.toUserProfile(): UserProfile = UserProfile(
        userId = userId,
        driverName = driverName,
        selectedCarId = selectedCarId,
        credits = credits,
        bestScore = bestScore,
        topSpeedKmh = topSpeedKmh,
        totalDriftMeters = totalDriftMeters,
        totalCheckpoints = totalCheckpoints,
        graphicsMode = graphicsMode,
        languageCode = languageCode,
        unlockedCars = unlockedCarsCsv.split(",").filter { it.isNotBlank() }.ifEmpty { listOf("apex_gt") },
        unlockedAchievements = unlockedAchievementsCsv.split(",").filter { it.isNotBlank() }
    )

    private companion object {
        const val TAG = "GameVM"
    }
}
