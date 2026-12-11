package com.local.oasislights.ui

import android.graphics.Color as AndroidColor
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.local.oasislights.R
import com.local.oasislights.OasisUiState
import com.local.oasislights.OasisViewModel
import com.local.oasislights.data.ColorSwatch
import com.local.oasislights.data.OasisConstants
import com.local.oasislights.data.OasisLight
import kotlinx.coroutines.launch
import kotlin.math.pow
import kotlin.math.roundToInt

internal val BgOled = Color(0xFF070709)
internal val CardSurface = Color(0xFF131317)
internal val CardElevated = Color(0xFF1A1A20)
internal val Hairline = Color(0xFF26262E)
internal val TextMain = Color(0xFFF6F6F8)
internal val TextSub = Color(0xFFB0B0BC)
internal val WarmGold = Color(0xFFFFBF78)
internal val ErrorCoral = Color(0xFFFF6B6B)

private fun kelvinToComposeColor(kelvin: Int): Color {
    val t = ((kelvin - 1000) / 3000f).coerceIn(0f, 1f)
    val g = (68 + 178 * t.toDouble().pow(0.82)).roundToInt().coerceIn(0, 255)
    val b = (14 + 225 * t.toDouble().pow(1.38)).roundToInt().coerceIn(0, 255)
    return Color(255, g, b)
}

private fun lightDisplayColor(on: Boolean, kelvin: Int, colorRgb: Int?): Color {
    if (!on) return Color(0xFF3A3A44)
    return if (colorRgb != null) Color(0xFF000000.toInt() or (colorRgb and 0xFFFFFF))
    else kelvinToComposeColor(kelvin)
}

private fun inferRoomTitle(lights: List<OasisLight>): String {
    val prefixes = lights.mapNotNull { l ->
        Regex("^(.+?)[- ]ambient\\d*[- ]?", RegexOption.IGNORE_CASE)
            .find(l.name)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }.distinct()
    return if (prefixes.size == 1) prefixes.first() else "Oasis Lights"
}

private fun shortBulbName(name: String, roomPrefix: String? = null): String {
    var cleaned = name
    if (!roomPrefix.isNullOrBlank()) {
        cleaned = cleaned.replace(Regex("^${Regex.escape(roomPrefix)}[- ]?", RegexOption.IGNORE_CASE), "")
    }
    return cleaned
        .replace(Regex("^ambient\\d*[- ]?", RegexOption.IGNORE_CASE), "Bulb ")
        .trim()
        .ifEmpty { name }
}

@Composable
fun OasisRoot(vm: OasisViewModel) {
    val ui by vm.state.collectAsState()
    MaterialTheme(colorScheme = darkColorScheme(primary = WarmGold, background = BgOled, surface = CardSurface, onSurface = TextMain)) {
    Surface(modifier = Modifier.fillMaxSize(), color = BgOled) {
        if (!ui.signedIn) {
            LoginScreen(ui = ui, onLogin = vm::login)
        } else {
            DashboardScreen(vm = vm, ui = ui)
        }
    }
}

}

@Composable
private fun LoginScreen(ui: OasisUiState, onLogin: (String, String) -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(WarmGold.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(500f, 220f),
                    radius = 900f,
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 28.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colorResource(R.color.oasis_icon_background)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.oasis_mark),
                    contentDescription = null,
                    modifier = Modifier.size(43.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text("Oasis", color = TextMain, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "Sign in to control your bulbs directly from anywhere.",
                color = TextSub,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(28.dp))

            val fieldColors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = WarmGold,
                unfocusedBorderColor = Hairline,
                focusedContainerColor = CardSurface,
                unfocusedContainerColor = CardSurface,
                focusedTextColor = TextMain,
                unfocusedTextColor = TextMain,
                focusedLabelColor = WarmGold,
                unfocusedLabelColor = TextSub,
                cursorColor = WarmGold,
            )

            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            if (ui.error != null) {
                Spacer(Modifier.height(12.dp))
                Text(ui.error, color = ErrorCoral, fontSize = 13.sp)
            }

            Spacer(Modifier.height(22.dp))
            Button(
                onClick = { onLogin(email, password) },
                enabled = !ui.loading && email.isNotBlank() && password.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = WarmGold, contentColor = BgOled),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
            ) {
                if (ui.loading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = BgOled, strokeWidth = 2.dp)
                } else {
                    Text("Sign In", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DashboardScreen(vm: OasisViewModel, ui: OasisUiState) {
    var selectedLightId by remember { mutableStateOf<String?>(null) }
    var mainTab by remember { mutableIntStateOf(0) } // 0 = Lights, 1 = Schedules
    var roomTab by remember { mutableIntStateOf(0) } // 0 = Warmth, 1 = Color
    val activeLight = ui.lights.firstOrNull { it.id == selectedLightId }
    val savedColorUndo = remember { SnackbarHostState() }
    val dashboardScroll = rememberScrollState()
    val scope = rememberCoroutineScope()

    fun removeSavedColor(rgb: Int) {
        val index = vm.removeCustomColor(rgb) ?: return
        savedColorUndo.currentSnackbarData?.dismiss()
        scope.launch {
            val result = savedColorUndo.showSnackbar(
                message = "Removed ${OasisConstants.formatHex(rgb)}",
                actionLabel = "Undo",
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                vm.restoreCustomColor(rgb, index)
            }
        }
    }

    val anyOn = ui.lights.any { it.power }
    val onLights = ui.lights.filter { it.power }
    val refLights = onLights.ifEmpty { ui.lights }
    val avgB = if (refLights.isNotEmpty()) refLights.map { it.brightness }.average().roundToInt() else 80
    val avgK = if (refLights.isNotEmpty()) ((refLights.map { it.kelvin }.average() / 100.0).roundToInt() * 100) else 2800
    val colorLights = onLights.mapNotNull { it.colorRgb }
    val roomColorRgb = if (anyOn && colorLights.isNotEmpty() && colorLights.size == onLights.size) colorLights.first() else null

    val targetAmbient = if (anyOn) {
        lightDisplayColor(true, avgK, roomColorRgb).copy(alpha = (0.05f + 0.07f * (avgB / 100f)))
    } else {
        Color.Transparent
    }
    val ambientGlow by animateColorAsState(targetAmbient, animationSpec = tween(450), label = "ambient")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgOled)
            .background(
                Brush.verticalGradient(
                    colors = listOf(ambientGlow, BgOled),
                    startY = 0f,
                    endY = 950f,
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .drawWithContent {
                    drawContent()
                    if (activeLight == null && savedColorUndo.currentSnackbarData != null && dashboardScroll.canScrollForward) {
                        val fadeStart = (size.height - 20.dp.toPx()).coerceAtLeast(0f)
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color.Transparent, BgOled),
                                startY = fadeStart,
                                endY = size.height,
                            ),
                            topLeft = Offset(0f, fadeStart),
                            size = Size(size.width, size.height - fadeStart),
                        )
                    }
                }
                .verticalScroll(dashboardScroll)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val roomTitle = remember(ui.lights) { inferRoomTitle(ui.lights) }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        roomTitle,
                        color = TextMain,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp,
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val onlineCount = ui.lights.count { it.online }
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (onlineCount > 0) Color(0xFF34D399) else ErrorCoral)
                        )
                        Text("$onlineCount/${ui.lights.size} online", color = TextSub, fontSize = 12.sp)
                    }
                }
                var menuOpen by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { menuOpen = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("More", color = TextSub) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Refresh lights") }, onClick = { menuOpen = false; vm.refresh() })
                        DropdownMenuItem(text = { Text("Sign out") }, onClick = { menuOpen = false; vm.signOut() })
                    }
                }
            }

            if (ui.error != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ErrorCoral.copy(alpha = 0.14f))
                        .border(1.dp, ErrorCoral.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(ui.error, color = ErrorCoral, fontSize = 13.sp)
                }
            }

            val scheduleCount = ui.automations.size + ui.colorSchedules.size
            SegmentedControl(listOf("Lights", "Schedules ($scheduleCount)"), mainTab) { mainTab = it }

            if (mainTab == 1) {
                SchedulesContent(
                    automations = ui.automations,
                    paused = ui.automationsPaused,
                    colorSchedules = ui.colorSchedules,
                    savedColors = ui.savedColors,
                    onTogglePaused = vm::setAutomationsPaused,
                    onToggleItem = vm::toggleAutomation,
                    onSaveItem = vm::saveAutomation,
                    onDeleteItem = vm::deleteAutomation,
                    onToggleColorSchedule = vm::toggleColorSchedule,
                    onSaveColorSchedule = vm::saveColorSchedule,
                    onDeleteColorSchedule = vm::deleteColorSchedule,
                )
            } else {
            // Master Room Control Panel
            if (ui.lights.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(CardSurface.copy(alpha = 0.92f))
                        .border(
                            1.dp,
                            Hairline,
                            RoundedCornerShape(24.dp),
                        )
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Top row: status + big master power pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            GlowOrb(on = anyOn, brightness = avgB, kelvin = avgK, colorRgb = roomColorRgb, sizeDp = 42)
                            Column {
                                Text("Room lighting", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (anyOn) {
                                        "${onLights.size} lights on"
                                    } else {
                                        "All off"
                                    },
                                    color = TextSub,
                                    fontSize = 12.sp,
                                )
                            }
                        }

                        OasisSwitch(
                            label = "Room power",
                            checked = anyOn,
                            onChange = vm::setAllPower,
                        )
                    }

                    // Thick tactile brightness bar
                    BrightnessBar(
                        brightness = avgB,
                        onChange = { vm.setAllBrightness(it) },
                    )

                    // Segmented Warmth | Color switcher
                    SegmentedControl(
                        labels = listOf("Warmth", "Color"),
                        selected = roomTab,
                        onSelect = { roomTab = it },
                    )

                    if (roomTab == 0) {
                        KelvinSpectrumSlider(
                            kelvin = avgK,
                            onChange = { vm.setAllKelvin(it, immediate = false) },
                        )
                        WarmthPresetStrip(
                            selectedKelvin = if (anyOn && roomColorRgb == null) avgK else null,
                            onSelect = { vm.setAllKelvin(it, immediate = true) },
                        )
                    } else {
                        InlineColorPad(
                            currentRgb = roomColorRgb ?: 0x2563EB,
                            savedColors = ui.savedColors,
                            onColorChange = { rgb, imm -> vm.setAllColor(rgb, immediate = imm) },
                            onSaveColor = vm::saveCustomColor,
                            onRemoveSavedColor = ::removeSavedColor,
                        )
                    }
                }
            }

            // Individual Bulbs 2x2 Grid
            if (ui.lights.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Your lights", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("Tap to adjust", color = TextSub, fontSize = 11.sp)
                }

                val tileRoomPrefix = remember(ui.lights) {
                    inferRoomTitle(ui.lights).takeIf { it != "Oasis Lights" }
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ui.lights.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            pair.forEach { light ->
                                BulbTile(
                                    light = light,
                                    roomPrefix = tileRoomPrefix,
                                    modifier = Modifier.weight(1f),
                                    onToggle = { vm.setLightPower(light, !light.power) },
                                    onOpen = { selectedLightId = light.id },
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else if (!ui.loading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("No bulbs found", color = TextSub, fontSize = 14.sp)
                }
            }
            }

            Spacer(Modifier.height(12.dp))
        }

        if (activeLight == null) {
            SavedColorUndoHost(savedColorUndo)
        }
    }

    // Individual Bulb Bottom Sheet
    if (activeLight != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var bulbTab by remember(activeLight.id) { mutableIntStateOf(if (activeLight.colorRgb != null) 1 else 0) }

        ModalBottomSheet(
            onDismissRequest = { selectedLightId = null },
            sheetState = sheetState,
            containerColor = CardSurface,
            dragHandle = { SheetHandle() },
        ) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            GlowOrb(
                                on = activeLight.power,
                                brightness = activeLight.brightness,
                                kelvin = activeLight.kelvin,
                                colorRgb = activeLight.colorRgb,
                                sizeDp = 44,
                            )
                            Column {
                                Text(
                                    shortBulbName(activeLight.name, inferRoomTitle(ui.lights)),
                                    color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    if (activeLight.power) {
                                        "${activeLight.brightness}% · ${activeLight.colorRgb?.let(OasisConstants::formatHex) ?: "${activeLight.kelvin} K"}"
                                    } else {
                                        "Off"
                                    },
                                    color = TextSub,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                        OasisSwitch(
                            label = "Bulb power",
                            checked = activeLight.power,
                            onChange = { vm.setLightPower(activeLight, it) },
                        )
                        TextButton(onClick = { selectedLightId = null }) {
                            Text("Done")
                        }
                    }

                    BrightnessBar(
                        brightness = activeLight.brightness,
                        onChange = { vm.setLightBrightness(activeLight, it) },
                    )

                    SegmentedControl(listOf("Warmth", "Color"), selected = bulbTab, onSelect = { bulbTab = it })

                    if (bulbTab == 0) {
                        KelvinSpectrumSlider(
                            kelvin = activeLight.kelvin,
                            onChange = { vm.setLightKelvin(activeLight, it, immediate = false) },
                        )
                        WarmthPresetStrip(
                            selectedKelvin = if (activeLight.power && activeLight.colorRgb == null) activeLight.kelvin else null,
                            onSelect = { vm.setLightKelvin(activeLight, it, immediate = true) },
                        )
                    } else {
                        InlineColorPad(
                            currentRgb = activeLight.colorRgb ?: 0x2563EB,
                            savedColors = ui.savedColors,
                            onColorChange = { rgb, imm -> vm.setLightColor(activeLight, rgb, immediate = imm) },
                            onSaveColor = vm::saveCustomColor,
                            onRemoveSavedColor = ::removeSavedColor,
                        )
                    }
                }
                SavedColorUndoHost(savedColorUndo)
            }
        }
    }
}

@Composable
private fun SavedColorUndoHost(state: SnackbarHostState) {
    SnackbarHost(hostState = state, modifier = Modifier.fillMaxWidth()) { data ->
        Snackbar(
            snackbarData = data,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).heightIn(min = 48.dp),
            containerColor = CardElevated,
            contentColor = TextMain,
            actionColor = WarmGold,
            actionContentColor = WarmGold,
        )
    }
}

@Composable
internal fun SheetHandle() {
    Box(
        Modifier.padding(vertical = 12.dp).width(38.dp).height(4.dp)
            .clip(CircleShape).background(TextSub.copy(alpha = 0.35f)),
    )
}

@Composable
internal fun OasisSwitch(label: String, checked: Boolean, muted: Boolean = false, onChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        modifier = Modifier.semantics { contentDescription = label },
        colors = SwitchDefaults.colors(
            checkedThumbColor = if (muted) TextSub else BgOled,
            checkedTrackColor = if (muted) Hairline else WarmGold,
            uncheckedThumbColor = TextSub,
            uncheckedTrackColor = CardElevated,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LightSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    gradient: Brush? = null,
    thumbColor: Color = WarmGold,
    onChange: (Float) -> Unit,
) {
    val fraction = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = range,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        thumb = {
            Box(
                Modifier.size(22.dp).clip(CircleShape).background(thumbColor)
                    .border(2.dp, TextMain, CircleShape),
            )
        },
        track = {
            Box(
                Modifier.fillMaxWidth().height(8.dp).clip(CircleShape)
                    .then(if (gradient == null) Modifier.background(Hairline) else Modifier.background(gradient)),
            ) {
                if (gradient == null) {
                    Box(Modifier.fillMaxWidth(fraction).height(8.dp).background(WarmGold))
                }
            }
        },
    )
}

@Composable
private fun BrightnessBar(brightness: Int, onChange: (Int) -> Unit) {
    Column {
        ControlLabel("Brightness", "$brightness%")
        LightSlider("Brightness", brightness.toFloat().coerceIn(1f, 100f), 1f..100f) {
            onChange(it.roundToInt())
        }
    }
}

@Composable
internal fun ControlLabel(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = TextSub, fontSize = 13.sp)
        Text(value, color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun SegmentedControl(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CardElevated)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { idx, label ->
            val isSel = selected == idx
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (isSel) Color(0xFF2B2B34) else Color.Transparent)
                    .selectable(selected = isSel, role = Role.Tab) { onSelect(idx) }
                    .heightIn(min = 48.dp)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (isSel) TextMain else TextSub,
                    fontSize = 13.sp,
                    fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
internal fun KelvinSpectrumSlider(kelvin: Int, onChange: (Int) -> Unit) {
    Column {
        ControlLabel("Temperature", "${kelvin} K")
        LightSlider(
            "Color temperature", kelvin.toFloat().coerceIn(1000f, 4000f), 1000f..4000f,
            gradient = Brush.horizontalGradient(listOf(kelvinToComposeColor(1000), kelvinToComposeColor(4000))),
            thumbColor = kelvinToComposeColor(kelvin),
        ) {
            onChange((it / 100).roundToInt() * 100)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Warm \u00B7 1000 K", color = TextSub, fontSize = 13.sp)
            Text("Cool \u00B7 4000 K", color = TextSub, fontSize = 13.sp)
        }
    }
}

@Composable
private fun WarmthPresetStrip(selectedKelvin: Int?, onSelect: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selected = OasisConstants.WHITE_PRESETS.firstOrNull { it.kelvin == selectedKelvin }
    val selectedPresetRequester = remember { BringIntoViewRequester() }
    var selectedPresetPlaced by remember(expanded, selectedKelvin) { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(150),
        label = "Preset chevron",
    )
    LaunchedEffect(expanded, selectedPresetPlaced) {
        if (expanded && selectedPresetPlaced) {
            selectedPresetRequester.bringIntoView()
        }
    }
    BackHandler(enabled = expanded) { expanded = false }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardElevated),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .clickable(role = Role.Button) { expanded = !expanded }
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(
                selected?.let { kelvinToComposeColor(it.kelvin) } ?: TextSub,
            ))
            Text("Warmth presets", color = TextMain, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(selected?.name ?: "Choose", color = WarmGold, fontSize = 13.sp)
            Icon(
                painter = painterResource(R.drawable.ic_chevron_down),
                contentDescription = null,
                modifier = Modifier.size(16.dp).rotate(chevronRotation),
                tint = TextSub,
            )
        }
        if (expanded) {
            HorizontalDivider(color = Hairline)
            OasisConstants.WHITE_PRESETS.sortedBy { it.kelvin }.forEach { preset ->
                val active = preset.kelvin == selectedKelvin
                DropdownMenuItem(
                    text = { Text(preset.name, color = if (active) WarmGold else TextMain) },
                    leadingIcon = {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(kelvinToComposeColor(preset.kelvin)))
                    },
                    trailingIcon = {
                        Text(if (active) "\u2713  ${preset.kelvin} K" else "${preset.kelvin} K", color = TextSub)
                    },
                    modifier = Modifier.semantics { this.selected = active }.then(
                        if (active) Modifier
                            .bringIntoViewRequester(selectedPresetRequester)
                            .onGloballyPositioned { selectedPresetPlaced = it.isAttached }
                        else Modifier,
                    ),
                    onClick = {
                        expanded = false
                        onSelect(preset.kelvin)
                    },
                )
            }
        }
    }
}

@Composable
private fun InlineColorPad(
    currentRgb: Int,
    savedColors: List<Int>,
    onColorChange: (Int, Boolean) -> Unit,
    onSaveColor: (Int) -> Unit,
    onRemoveSavedColor: (Int) -> Unit,
) {
    var draft by remember(currentRgb) { mutableIntStateOf(currentRgb) }
    var hexInput by remember(currentRgb) { mutableStateOf(OasisConstants.formatHex(currentRgb)) }
    var applied by remember { mutableStateOf(false) }
    val hsv = FloatArray(3).also { AndroidColor.colorToHSV(0xFF000000.toInt() or draft, it) }
    // Keep hue meaningful at zero saturation so white can be tinted again.
    var hue by remember(currentRgb) { mutableFloatStateOf(hsv[0]) }
    val focus = LocalFocusManager.current
    fun update(rgb: Int) {
        draft = rgb and 0xFFFFFF
        hexInput = OasisConstants.formatHex(draft)
        applied = false
    }
    fun apply() {
        val rgb = hexInput.removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16) ?: return
        update(rgb)
        onColorChange(rgb, true)
        applied = true
        focus.clearFocus()
    }
    val valid = hexInput.removePrefix("#").let { it.length == 6 && it.toIntOrNull(16) != null }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF000000.toInt() or draft)).border(1.dp, TextSub, RoundedCornerShape(12.dp)))
            Column {
                Text(if (applied) "Color update requested" else "Preview color", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(if (applied) "Choose another color to preview" else "Tap Apply color to update the lights", color = TextSub, fontSize = 12.sp)
            }
        }
        val preview = Color(0xFF000000.toInt() or draft)
        val pureHue = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, hsv[2])))
        Column {
            ControlLabel("Hue", "${hue.roundToInt()}\u00B0")
            LightSlider(
                "Hue", hue, 0f..360f,
                gradient = Brush.horizontalGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)),
                thumbColor = preview,
            ) {
                hue = it
                update(AndroidColor.HSVToColor(floatArrayOf(hue, hsv[1], hsv[2])))
            }
        }
        Column {
            ControlLabel("Saturation", "${(hsv[1] * 100).roundToInt()}%")
            LightSlider(
                "Color saturation", hsv[1],
                gradient = Brush.horizontalGradient(listOf(Color(hsv[2], hsv[2], hsv[2]), pureHue)),
                thumbColor = preview,
            ) {
                update(AndroidColor.HSVToColor(floatArrayOf(hue, it, hsv[2])))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(value = hexInput, onValueChange = { raw ->
                hexInput = "#" + raw.removePrefix("#").uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                hexInput.removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)?.let {
                    draft = it
                    val changedHsv = FloatArray(3).also { v -> AndroidColor.colorToHSV(0xFF000000.toInt() or it, v) }
                    hue = changedHsv[0]
                }
                applied = false
            }, label = { Text("Hex color") }, singleLine = true, isError = !valid,
                supportingText = if (!valid) { { Text("Enter six hexadecimal digits") } } else null,
                textStyle = androidx.compose.ui.text.TextStyle(color = TextMain, fontFamily = FontFamily.Monospace, fontSize = 15.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { apply() }),
                shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
            Button(
                onClick = { apply() },
                enabled = valid,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WarmGold, contentColor = BgOled),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) {
                Text("Apply color", fontWeight = FontWeight.SemiBold)
            }
        }
        val selectedPreset = OasisConstants.COLOR_SWATCHES.firstOrNull { it.rgb == draft }
        ControlLabel("Color presets", selectedPreset?.name.orEmpty())
        ColorSwatchGrid(OasisConstants.COLOR_SWATCHES, draft) { rgb ->
            update(rgb)
            val swatchHsv = FloatArray(3)
            AndroidColor.colorToHSV(0xFF000000.toInt() or rgb, swatchHsv)
            hue = swatchHsv[0]
        }
        TextButton(onClick = { onSaveColor(draft) }, enabled = valid) {
            Text("Save color")
        }
        SavedColorChoices(
            colors = savedColors,
            selected = draft,
            onSelect = { rgb ->
                update(rgb)
                val savedHsv = FloatArray(3)
                AndroidColor.colorToHSV(0xFF000000.toInt() or rgb, savedHsv)
                hue = savedHsv[0]
            },
            onRemove = onRemoveSavedColor,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SavedColorChoices(
    colors: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onRemove: ((Int) -> Unit)? = null,
) {
    if (colors.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Saved colors", color = TextSub, fontSize = 13.sp)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            colors.forEach { rgb ->
                val active = rgb == selected
                val hex = OasisConstants.formatHex(rgb)
                val shape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier.clip(shape).background(CardElevated)
                        .border(1.dp, if (active) WarmGold else Hairline, shape),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.selectable(selected = active, role = Role.RadioButton) {
                            onSelect(rgb)
                        }.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(20.dp).clip(CircleShape)
                                .background(Color(0xFF000000.toInt() or rgb))
                                .border(1.dp, TextSub, CircleShape),
                        )
                        Text(hex, color = TextMain, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                    }
                    if (onRemove != null) {
                        Box(
                            modifier = Modifier.size(48.dp)
                                .semantics { contentDescription = "Remove saved color $hex" }
                                .clickable(role = Role.Button) { onRemove(rgb) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("\u00D7", color = TextSub, fontSize = 18.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ColorSwatchGrid(swatches: List<ColorSwatch>, selected: Int, onSelect: (Int) -> Unit) {
    Column {
        swatches.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { swatch ->
                    val active = selected == swatch.rgb
                    Box(
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .selectable(selected = active, role = Role.RadioButton) { onSelect(swatch.rgb) }
                            .semantics { contentDescription = swatch.name },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(32.dp).clip(CircleShape)
                                .background(Color(0xFF000000.toInt() or swatch.rgb))
                                .border(if (active) 3.dp else 1.dp, if (active) Color.White else Hairline, CircleShape),
                        )
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun BulbTile(
    light: OasisLight,
    roomPrefix: String? = null,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    val tint = lightDisplayColor(light.power, light.kelvin, light.colorRgb)
    val bgBrush = if (light.power) {
        Brush.verticalGradient(
            listOf(tint.copy(alpha = 0.06f), CardSurface)
        )
    } else {
        Brush.verticalGradient(listOf(CardSurface, CardSurface))
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bgBrush)
            .border(
                1.dp,
                Hairline,
                RoundedCornerShape(20.dp),
            )
            .clickable(onClick = onOpen)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlowOrb(on = light.power, brightness = light.brightness, kelvin = light.kelvin, colorRgb = light.colorRgb, sizeDp = 30)
            OasisSwitch("Power for ${shortBulbName(light.name, roomPrefix)}", light.power) { onToggle() }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                shortBulbName(light.name, roomPrefix),
                color = TextMain,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val status = when {
                !light.online -> "Offline"
                !light.power -> "Off"
                light.syncing -> "${light.brightness}% · Syncing…"
                light.colorRgb != null -> "${light.brightness}% · ${OasisConstants.formatHex(light.colorRgb)}"
                else -> "${light.brightness}% · ${light.kelvin} K"
            }
            Text(
                status,
                color = if (!light.online) ErrorCoral else TextSub,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun GlowOrb(on: Boolean, brightness: Int, kelvin: Int, colorRgb: Int?, sizeDp: Int) {
    val core = lightDisplayColor(on, kelvin, colorRgb)
    val alpha = if (on) (0.40f + 0.60f * (brightness / 100f)).coerceIn(0.25f, 1f) else 0.30f

    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    listOf(
                        core.copy(alpha = alpha),
                        core.copy(alpha = alpha * 0.35f),
                        Color.Transparent,
                    )
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size((sizeDp * 0.42f).dp)
                .clip(CircleShape)
                .background(if (on) core else Color(0xFF2E2E36))
        )
    }
}
