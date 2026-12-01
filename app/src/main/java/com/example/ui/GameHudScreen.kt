package com.example.ui

import android.content.Context
import android.opengl.GLSurfaceView
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.AppLanguage
import com.example.data.model.CarSpec
import com.example.data.model.GraphicsMode
import com.example.data.model.PlayerTelemetry
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.engine.CityWorld
import com.example.engine.ControlInput
import com.example.engine.MetroGlRenderer
import com.example.engine.PhysicsSnapshot
import com.example.engine.RemoteCarState
import com.example.ui.theme.AmberNitro
import com.example.ui.theme.BrakeCrimson
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.ObsidianAsphalt
import com.example.ui.theme.TelemetryEmerald
import kotlinx.coroutines.delay

@Composable
fun GameHudScreen(
    viewModel: GameViewModel,
    onLanguageSelected: (AppLanguage) -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val profileState by viewModel.profile.collectAsStateWithLifecycle()
    val physics by viewModel.physics.collectAsStateWithLifecycle()
    val fps by viewModel.fps.collectAsStateWithLifecycle()
    val cameraMode by viewModel.cameraMode.collectAsStateWithLifecycle()
    val offlineMode by viewModel.offlineMode.collectAsStateWithLifecycle()
    val pendingSyncRuns by viewModel.pendingSyncRuns.collectAsStateWithLifecycle()
    val activeSessionId by viewModel.activeSessionId.collectAsStateWithLifecycle()
    val leaderboardState by viewModel.leaderboard.collectAsStateWithLifecycle()
    val remotePlayers by viewModel.remotePlayers.collectAsStateWithLifecycle()
    val unlockedAchievement by viewModel.unlockedAchievementBanner.collectAsStateWithLifecycle()

    var activePanel by remember { mutableStateOf(HudPanel.NONE) }
    var batteryPct by remember { mutableIntStateOf(readBatteryPercent(context)) }

    LaunchedEffect(Unit) {
        while (true) {
            batteryPct = readBatteryPercent(context)
            delay(15_000L)
        }
    }

    LaunchedEffect(unlockedAchievement) {
        if (unlockedAchievement != null) {
            delay(3500L)
            viewModel.dismissAchievementBanner()
        }
    }

    val controlInput = remember { ControlInput() }
    val renderer = remember {
        MetroGlRenderer(controlInput) { snap, currentFps ->
            viewModel.onTelemetrySample(snap, currentFps)
        }
    }

    val profile = (profileState as? UiState.Success)?.data ?: UserProfile()
    LaunchedEffect(profile.selectedCarId, profile.graphicsMode, cameraMode, remotePlayers) {
        renderer.currentCar = CarSpec.byId(profile.selectedCarId)
        renderer.graphicsMode = GraphicsMode.fromRaw(profile.graphicsMode)
        renderer.cameraMode = cameraMode
        renderer.remoteCars = remotePlayers
            .filter { it.userId != profile.userId }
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
    }

    var glSurfaceView by remember { mutableStateOf<GLSurfaceView?>(null) }
    DisposableEffect(lifecycleOwner, glSurfaceView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> glSurfaceView?.onResume()
                Lifecycle.Event.ON_PAUSE -> glSurfaceView?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    preserveEGLContextOnPause = true
                    setRenderer(renderer)
                    renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                    glSurfaceView = this
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Telemetry & Navigation Bar
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    // Left: Speedometer + Score + Sync Pill
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = CarbonSurface.copy(alpha = 0.78f),
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = "${physics.speedKmh.toInt()}",
                                    style = MaterialTheme.typography.displayLarge,
                                    color = if (physics.nitroActive) ElectricCyan else MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.hud_speed_unit),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberNitro,
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = "${stringResource(R.string.hud_score)} ${physics.runScore}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TelemetryEmerald
                                )
                                Text(
                                    text = "${profile.credits} ${stringResource(R.string.hud_credits)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberNitro
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "$fps ${stringResource(R.string.hud_fps)} • $batteryPct% ${stringResource(R.string.hud_battery)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = when {
                                        offlineMode -> stringResource(R.string.hud_offline)
                                        pendingSyncRuns > 0 -> stringResource(R.string.hud_pending_sync, pendingSyncRuns)
                                        else -> stringResource(R.string.hud_online)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (offlineMode) AmberNitro else TelemetryEmerald
                                )
                            }
                        }
                    }

                    // Right: Mini-map Radar + Menu Buttons
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MiniMapRadar(
                            physics = physics,
                            remotePlayers = remotePlayers.filter { it.userId != profile.userId }
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            HudIconBtn(Icons.Rounded.Videocam, stringResource(R.string.btn_camera), "hud_camera_btn") {
                                viewModel.cycleCameraMode()
                            }
                            HudIconBtn(Icons.Rounded.DirectionsCar, stringResource(R.string.btn_garage), "hud_garage_btn") {
                                activePanel = HudPanel.GARAGE
                            }
                            HudIconBtn(Icons.Rounded.Leaderboard, stringResource(R.string.btn_leaderboard), "hud_leaderboard_btn") {
                                activePanel = HudPanel.LEADERBOARD
                            }
                            HudIconBtn(
                                Icons.Rounded.Public,
                                stringResource(R.string.btn_multiplayer),
                                "hud_multiplayer_btn",
                                tint = if (activeSessionId != null) TelemetryEmerald else ElectricCyan
                            ) {
                                activePanel = HudPanel.MULTIPLAYER
                            }
                            HudIconBtn(Icons.Rounded.EmojiEvents, stringResource(R.string.btn_achievements), "hud_achievements_btn") {
                                activePanel = HudPanel.ACHIEVEMENTS
                            }
                            HudIconBtn(Icons.Rounded.Settings, stringResource(R.string.btn_settings), "hud_settings_btn") {
                                activePanel = HudPanel.SETTINGS
                            }
                        }
                    }
                }

                // Live Achievement Toast
                AnimatedVisibility(visible = unlockedAchievement != null) {
                    unlockedAchievement?.let { ach ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = TelemetryEmerald.copy(alpha = 0.92f)
                        ) {
                            Text(
                                text = stringResource(R.string.achievement_banner, ach.title),
                                style = MaterialTheme.typography.labelLarge,
                                color = ObsidianAsphalt,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            // Bottom Multi-Touch Driving Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                // Left Steering Pair
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HoldControlButton(
                        label = null,
                        icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.btn_steer_left),
                        accent = ElectricCyan,
                        modifier = Modifier
                            .size(72.dp)
                            .testTag("steer_left_button"),
                        onPressChange = { pressed ->
                            controlInput.steer = if (pressed) -1f else if (controlInput.steer < 0f) 0f else controlInput.steer
                        }
                    )
                    HoldControlButton(
                        label = null,
                        icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.btn_steer_right),
                        accent = ElectricCyan,
                        modifier = Modifier
                            .size(72.dp)
                            .testTag("steer_right_button"),
                        onPressChange = { pressed ->
                            controlInput.steer = if (pressed) 1f else if (controlInput.steer > 0f) 0f else controlInput.steer
                        }
                    )
                }

                // Center Nitro Gauge & Drift status
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.width(110.dp)
                ) {
                    if (physics.drifting) {
                        Text(
                            text = stringResource(R.string.hud_drift),
                            style = MaterialTheme.typography.labelLarge,
                            color = AmberNitro
                        )
                    }
                    LinearProgressIndicator(
                        progress = { physics.nitroCharge },
                        color = ElectricCyan,
                        trackColor = CarbonSurface.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                    )
                }

                // Right Pedals: Drift/Brake + Nitro + Gas
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    HoldControlButton(
                        label = stringResource(R.string.btn_brake),
                        icon = null,
                        contentDescription = stringResource(R.string.btn_brake),
                        accent = BrakeCrimson,
                        modifier = Modifier
                            .size(width = 68.dp, height = 64.dp)
                            .testTag("brake_button"),
                        onPressChange = { pressed -> controlInput.brake = if (pressed) 1f else 0f }
                    )
                    HoldControlButton(
                        label = stringResource(R.string.btn_nitro),
                        icon = Icons.Rounded.Bolt,
                        contentDescription = stringResource(R.string.btn_nitro),
                        accent = AmberNitro,
                        modifier = Modifier
                            .size(width = 68.dp, height = 64.dp)
                            .testTag("nitro_button"),
                        onPressChange = { pressed -> controlInput.nitro = pressed }
                    )
                    HoldControlButton(
                        label = stringResource(R.string.btn_gas),
                        icon = null,
                        contentDescription = stringResource(R.string.btn_gas),
                        accent = TelemetryEmerald,
                        modifier = Modifier
                            .size(width = 76.dp, height = 84.dp)
                            .testTag("gas_button"),
                        onPressChange = { pressed -> controlInput.throttle = if (pressed) 1f else 0f }
                    )
                }
            }
        }

        // Modal Sheets
        if (activePanel != HudPanel.NONE) {
            val modalTitle = when (activePanel) {
                HudPanel.GARAGE -> stringResource(R.string.garage_title)
                HudPanel.LEADERBOARD -> stringResource(R.string.leaderboard_title)
                HudPanel.MULTIPLAYER -> stringResource(R.string.multiplayer_title)
                HudPanel.ACHIEVEMENTS -> stringResource(R.string.achievements_title)
                HudPanel.SETTINGS -> stringResource(R.string.settings_title)
                HudPanel.NONE -> ""
            }
            HudModalContainer(title = modalTitle, onClose = { activePanel = HudPanel.NONE }) {
                when (activePanel) {
                    HudPanel.GARAGE -> GaragePanelContent(
                        profile = profile,
                        onSelectOrUnlock = { viewModel.selectOrUnlockCar(it) }
                    )
                    HudPanel.LEADERBOARD -> LeaderboardPanelContent(
                        state = leaderboardState,
                        currentUserId = profile.userId,
                        profile = profile
                    )
                    HudPanel.MULTIPLAYER -> MultiplayerPanelContent(
                        activeSessionId = activeSessionId,
                        remotePlayers = remotePlayers,
                        onJoinDistrict = { id, title, dist -> viewModel.joinDistrict(id, title, dist) },
                        onLeaveDistrict = { viewModel.leaveDistrict() },
                        onSendCallout = { viewModel.sendRadioCallout(it) }
                    )
                    HudPanel.ACHIEVEMENTS -> AchievementsPanelContent(profile = profile)
                    HudPanel.SETTINGS -> SettingsPanelContent(
                        profile = profile,
                        offlineMode = offlineMode,
                        pendingSyncRuns = pendingSyncRuns,
                        onGraphicsModeChange = { viewModel.setGraphicsMode(it) },
                        onLanguageChange = { lang ->
                            viewModel.setLanguage(lang)
                            onLanguageSelected(lang)
                        },
                        onOfflineToggle = { viewModel.setOfflineMode(it) },
                        onUpdateDriverName = { viewModel.updateDriverName(it) },
                        onSyncNow = { viewModel.syncNow() },
                        onSignOut = {
                            activePanel = HudPanel.NONE
                            onSignOut()
                        }
                    )
                    HudPanel.NONE -> Unit
                }
            }
        }
    }
}

@Composable
private fun HudIconBtn(
    icon: ImageVector,
    contentDescription: String,
    tag: String,
    tint: Color = ElectricCyan,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = CarbonSurface.copy(alpha = 0.82f),
        border = BorderStroke(1.dp, GlassBorder)
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(48.dp)
                .testTag(tag)
        ) {
            Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun HoldControlButton(
    label: String?,
    icon: ImageVector?,
    contentDescription: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onPressChange: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                pressed = true
                onPressChange(true)
                waitForUpOrCancellation()
                pressed = false
                onPressChange(false)
            }
        },
        shape = RoundedCornerShape(18.dp),
        color = if (pressed) accent.copy(alpha = 0.85f) else CarbonSurface.copy(alpha = 0.78f),
        border = BorderStroke(1.5.dp, accent)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = if (pressed) ObsidianAsphalt else accent,
                    modifier = Modifier.size(28.dp)
                )
            }
            if (label != null) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (pressed) ObsidianAsphalt else accent
                )
            }
        }
    }
}

@Composable
private fun MiniMapRadar(
    physics: PhysicsSnapshot,
    remotePlayers: List<PlayerTelemetry>
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CarbonSurface.copy(alpha = 0.80f),
        border = BorderStroke(1.dp, GlassBorder),
        modifier = Modifier.size(84.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
            val scale = size.minDimension / (CityWorld.WORLD_LIMIT * 2f)
            val cx = size.width / 2f
            val cy = size.height / 2f

            // Checkpoint dot (amber/cyan)
            drawCircle(
                color = AmberNitro,
                radius = 4.5.dp.toPx(),
                center = Offset(
                    cx + physics.activeCheckpointX * scale,
                    cy + physics.activeCheckpointZ * scale
                )
            )

            // Remote players (emerald)
            remotePlayers.forEach { p ->
                drawCircle(
                    color = TelemetryEmerald,
                    radius = 3.dp.toPx(),
                    center = Offset(
                        cx + p.posX.toFloat() * scale,
                        cy + p.posZ.toFloat() * scale
                    )
                )
            }

            // Self player (cyan)
            drawCircle(
                color = ElectricCyan,
                radius = 4.dp.toPx(),
                center = Offset(
                    cx + physics.posX * scale,
                    cy + physics.posZ * scale
                )
            )
        }
    }
}

private fun readBatteryPercent(context: Context): Int {
    return try {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.coerceIn(0, 100) ?: 100
    } catch (_: Exception) {
        100
    }
}
