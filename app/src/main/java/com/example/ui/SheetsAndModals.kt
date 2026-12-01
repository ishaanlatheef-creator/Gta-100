package com.example.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AchievementDef
import com.example.data.model.AppLanguage
import com.example.data.model.CarSpec
import com.example.data.model.GraphicsMode
import com.example.data.model.LeaderboardEntry
import com.example.data.model.PlayerTelemetry
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.ui.theme.AmberNitro
import com.example.ui.theme.BrakeCrimson
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElevatedHudSurface
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.ObsidianAsphalt
import com.example.ui.theme.TelemetryEmerald

enum class HudPanel {
    NONE,
    GARAGE,
    LEADERBOARD,
    MULTIPLAYER,
    ACHIEVEMENTS,
    SETTINGS
}

@Composable
fun HudModalContainer(
    title: String,
    onClose: () -> Unit,
    content: @Composable () -> Unit
) {
    BackHandler { onClose() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianAsphalt.copy(alpha = 0.78f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 580.dp),
            shape = RoundedCornerShape(24.dp),
            color = CarbonSurface,
            border = BorderStroke(1.dp, GlassBorder)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = ElectricCyan
                    )
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("modal_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.btn_close),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                content()
            }
        }
    }
}

@Composable
fun GaragePanelContent(
    profile: UserProfile,
    onSelectOrUnlock: (CarSpec) -> Unit
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.height(420.dp)
    ) {
        items(CarSpec.CATALOG, key = { it.id }) { car ->
            val unlocked = car.id in profile.unlockedCars
            val equipped = car.id == profile.selectedCarId
            val canAfford = profile.credits >= car.unlockCost
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ElevatedHudSurface,
                border = BorderStroke(
                    width = if (equipped) 2.dp else 1.dp,
                    color = if (equipped) ElectricCyan else GlassBorder
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.DirectionsCar,
                                contentDescription = null,
                                tint = Color(car.bodyColorRgb[0], car.bodyColorRgb[1], car.bodyColorRgb[2]),
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(car.displayName, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    car.tagline,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Button(
                            onClick = { onSelectOrUnlock(car) },
                            enabled = equipped || unlocked || canAfford,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = when {
                                    equipped -> TelemetryEmerald
                                    unlocked -> ElectricCyan
                                    else -> AmberNitro
                                },
                                contentColor = ObsidianAsphalt
                            ),
                            modifier = Modifier.testTag("car_action_${car.id}")
                        ) {
                            Text(
                                text = when {
                                    equipped -> stringResource(R.string.garage_equipped)
                                    unlocked -> stringResource(R.string.garage_equip)
                                    canAfford -> stringResource(R.string.garage_unlock, car.unlockCost)
                                    else -> stringResource(R.string.garage_need_credits, car.unlockCost - profile.credits)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    StatBar("TOP SPEED ${(car.maxSpeedKmh).toInt()} KM/H", car.maxSpeedKmh / 340f, ElectricCyan)
                    StatBar("ACCEL ${(car.accelForce).toInt()}", car.accelForce / 55f, AmberNitro)
                }
            }
        }
    }
}

@Composable
private fun StatBar(label: String, progress: Float, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            color = color,
            trackColor = ObsidianAsphalt,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
        )
    }
}

@Composable
fun LeaderboardPanelContent(
    state: UiState<List<LeaderboardEntry>>,
    currentUserId: String,
    profile: UserProfile
) {
    val context = LocalContext.current
    val shareChooserTitle = stringResource(R.string.share_chooser_title)
    val carName = CarSpec.byId(profile.selectedCarId).displayName
    val shareBody = stringResource(
        R.string.share_record_template,
        profile.bestScore,
        profile.topSpeedKmh,
        carName
    )

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            onClick = { shareText(context, shareChooserTitle, shareBody) },
            colors = ButtonDefaults.buttonColors(containerColor = AmberNitro, contentColor = ObsidianAsphalt),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("share_record_button")
        ) {
            Icon(Icons.Rounded.Share, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.leaderboard_share_run), style = MaterialTheme.typography.labelLarge)
        }

        when (state) {
            is UiState.Loading -> {
                Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ElectricCyan)
                }
            }
            is UiState.Error -> {
                Text(state.message, color = BrakeCrimson, style = MaterialTheme.typography.bodyMedium)
            }
            is UiState.Success -> {
                if (state.data.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.leaderboard_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.height(320.dp)
                    ) {
                        itemsIndexed(state.data, key = { _, e -> e.id.ifBlank { e.userId } }) { idx, entry ->
                            val isSelf = entry.userId == currentUserId
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelf) ElectricCyan.copy(alpha = 0.14f) else ElevatedHudSurface,
                                border = BorderStroke(1.dp, if (isSelf) ElectricCyan else GlassBorder)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "#${idx + 1}",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (idx < 3) AmberNitro else ElectricCyan
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column {
                                            Text(entry.driverName, style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                "${CarSpec.byId(entry.carId).displayName} • ${entry.topSpeedKmh} KM/H",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${entry.bestScore}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TelemetryEmerald
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MultiplayerPanelContent(
    activeSessionId: String?,
    remotePlayers: List<PlayerTelemetry>,
    onJoinDistrict: (String, String, String) -> Unit,
    onLeaveDistrict: () -> Unit,
    onSendCallout: (String) -> Unit
) {
    val districts = listOf(
        Triple("metro_district_alpha", "Downtown Alpha", "DOWNTOWN"),
        Triple("metro_harbor_night", "Harbor Boulevard", "HARBOR"),
        Triple("metro_highway_run", "Skyline Overpass", "HIGHWAY")
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.multiplayer_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        districts.forEach { (id, title, code) ->
            val joined = activeSessionId == id
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ElevatedHudSurface,
                border = BorderStroke(1.dp, if (joined) TelemetryEmerald else GlassBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Public,
                            contentDescription = null,
                            tint = if (joined) TelemetryEmerald else ElectricCyan
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (joined) stringResource(R.string.multiplayer_drivers_count, remotePlayers.size)
                                else code,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (joined) onLeaveDistrict() else onJoinDistrict(id, title, code)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (joined) BrakeCrimson else ElectricCyan,
                            contentColor = ObsidianAsphalt
                        ),
                        modifier = Modifier.testTag("district_btn_$id")
                    ) {
                        Text(
                            text = if (joined) stringResource(R.string.multiplayer_leave)
                            else stringResource(R.string.multiplayer_join),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        if (activeSessionId != null) {
            Text(
                text = stringResource(R.string.multiplayer_callout_hint),
                style = MaterialTheme.typography.labelSmall,
                color = AmberNitro
            )
            val callouts = listOf(
                stringResource(R.string.callout_race),
                stringResource(R.string.callout_drift),
                stringResource(R.string.callout_follow),
                stringResource(R.string.callout_gg)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                callouts.forEachIndexed { idx, msg ->
                    OutlinedButton(
                        onClick = { onSendCallout(msg) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("callout_btn_$idx")
                    ) {
                        Text(msg, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun AchievementsPanelContent(profile: UserProfile) {
    val context = LocalContext.current
    val chooserTitle = stringResource(R.string.share_chooser_title)
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.height(380.dp)
    ) {
        items(AchievementDef.ALL, key = { it.id }) { item ->
            val unlocked = item.id in profile.unlockedAchievements
            val shareText = stringResource(R.string.share_achievement_template, item.title, item.criteriaLabel)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ElevatedHudSurface,
                border = BorderStroke(1.dp, if (unlocked) TelemetryEmerald else GlassBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (unlocked) Icons.Rounded.EmojiEvents else Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = if (unlocked) AmberNitro else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(item.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                item.criteriaLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (unlocked) {
                        IconButton(
                            onClick = { shareText(context, chooserTitle, shareText) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("share_ach_${item.id}")
                        ) {
                            Icon(
                                Icons.Rounded.Share,
                                contentDescription = stringResource(R.string.btn_share),
                                tint = ElectricCyan
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsPanelContent(
    profile: UserProfile,
    offlineMode: Boolean,
    pendingSyncRuns: Int,
    onGraphicsModeChange: (GraphicsMode) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onOfflineToggle: (Boolean) -> Unit,
    onUpdateDriverName: (String) -> Unit,
    onSyncNow: () -> Unit,
    onSignOut: () -> Unit
) {
    var handleInput by remember(profile.driverName) { mutableStateOf(profile.driverName) }
    val currentGraphics = GraphicsMode.fromRaw(profile.graphicsMode)
    val currentLang = AppLanguage.fromCode(profile.languageCode)

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.height(420.dp)
    ) {
        item {
            Text(stringResource(R.string.settings_graphics), style = MaterialTheme.typography.labelLarge, color = ElectricCyan)
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GraphicsMode.entries.forEach { mode ->
                    val labelRes = when (mode) {
                        GraphicsMode.BATTERY -> R.string.graphics_battery
                        GraphicsMode.BALANCED -> R.string.graphics_balanced
                        GraphicsMode.ULTRA -> R.string.graphics_ultra
                    }
                    FilterChip(
                        selected = currentGraphics == mode,
                        onClick = { onGraphicsModeChange(mode) },
                        leadingIcon = {
                            Icon(
                                if (mode == GraphicsMode.BATTERY) Icons.Rounded.BatteryChargingFull else Icons.Rounded.Speed,
                                contentDescription = null
                            )
                        },
                        label = { Text(stringResource(labelRes)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricCyan,
                            selectedLabelColor = ObsidianAsphalt,
                            selectedLeadingIconColor = ObsidianAsphalt
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("graphics_mode_${mode.name}")
                    )
                }
            }
        }

        item {
            Text(stringResource(R.string.language_label), style = MaterialTheme.typography.labelLarge, color = ElectricCyan)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppLanguage.entries.forEach { lang ->
                    FilterChip(
                        selected = currentLang == lang,
                        onClick = { onLanguageChange(lang) },
                        label = { Text(lang.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AmberNitro,
                            selectedLabelColor = ObsidianAsphalt
                        ),
                        modifier = Modifier.testTag("settings_lang_${lang.code}")
                    )
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ElevatedHudSurface,
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (offlineMode) Icons.Rounded.CloudOff else Icons.Rounded.CloudDone,
                                contentDescription = null,
                                tint = if (offlineMode) AmberNitro else TelemetryEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_offline_mode), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            stringResource(R.string.settings_offline_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = offlineMode,
                        onCheckedChange = onOfflineToggle,
                        modifier = Modifier.testTag("offline_mode_switch")
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = handleInput,
                    onValueChange = { handleInput = it.take(32) },
                    label = { Text(stringResource(R.string.settings_driver_name)) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("driver_name_input")
                )
                Button(
                    onClick = { onUpdateDriverName(handleInput) },
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("save_handle_button")
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = stringResource(R.string.settings_save_handle))
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onSyncNow,
                    colors = ButtonDefaults.buttonColors(containerColor = TelemetryEmerald, contentColor = ObsidianAsphalt),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("sync_now_button")
                ) {
                    Text(
                        text = if (pendingSyncRuns > 0) stringResource(R.string.hud_pending_sync, pendingSyncRuns)
                        else stringResource(R.string.btn_save_cloud),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = onSignOut,
                    border = BorderStroke(1.dp, BrakeCrimson),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = BrakeCrimson)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.btn_sign_out), color = BrakeCrimson)
                }
            }
        }
    }
}

private fun shareText(context: Context, chooserTitle: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, chooserTitle))
}
