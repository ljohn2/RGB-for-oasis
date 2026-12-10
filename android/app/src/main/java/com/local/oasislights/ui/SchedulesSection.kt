package com.local.oasislights.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.local.oasislights.data.ColorSwatch
import com.local.oasislights.data.AutomationStartTime
import com.local.oasislights.data.OasisAutomation
import com.local.oasislights.data.OasisColorSchedule
import com.local.oasislights.data.OasisConstants
import java.util.UUID
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt


private val DAY_LABELS = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
private val FULL_DAY_NAMES = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
private val FADE_OPTIONS = listOf(
    0 to "Instant",
    60 to "1m",
    300 to "5m",
    900 to "15m",
    1800 to "30m",
    3600 to "60m",
)

private fun schKelvinColor(kelvin: Int): Color {
    val t = ((kelvin - 1000) / 3000f).coerceIn(0f, 1f)
    val g = (68 + 178 * t.toDouble().pow(0.82)).roundToInt().coerceIn(0, 255)
    val b = (14 + 225 * t.toDouble().pow(1.38)).roundToInt().coerceIn(0, 255)
    return Color(255, g, b)
}

private fun formatStartTime(st: AutomationStartTime): String {
    return when (st.type) {
        "sunrise" -> when {
            st.offset == 0 -> "Sunrise"
            st.offset < 0 -> "${abs(st.offset)}m before Sunrise"
            else -> "${st.offset}m after Sunrise"
        }
        "sunset" -> when {
            st.offset == 0 -> "Sunset"
            st.offset < 0 -> "${abs(st.offset)}m before Sunset"
            else -> "${st.offset}m after Sunset"
        }
        else -> {
            val total = st.minutes.coerceIn(0, 1439)
            val h24 = total / 60
            val m = total % 60
            val ampm = if (h24 < 12) "AM" else "PM"
            val h12 = when {
                h24 == 0 -> 12
                h24 > 12 -> h24 - 12
                else -> h24
            }
            String.format("%d:%02d %s", h12, m, ampm)
        }
    }
}

private fun formatDays(mask: Int): String {
    if (mask == 127) return "Every day"
    if (mask == 0) return "No days"
    if (mask == 0b0111110) return "Weekdays"
    if (mask == 0b1000001) return "Weekends"
    return (0..6).filter { (mask and (1 shl it)) != 0 }.joinToString(", ") { DAY_LABELS[it] }
}

private fun formatFade(sec: Int): String {
    return when {
        sec <= 0 -> "Instant"
        sec < 60 -> "${sec}s fade"
        else -> "${sec / 60}m fade"
    }
}

@Composable
fun SchedulesContent(
    automations: List<OasisAutomation>,
    paused: Boolean,
    colorSchedules: List<OasisColorSchedule>,
    savedColors: List<Int>,
    onTogglePaused: (Boolean) -> Unit,
    onToggleItem: (String, Boolean) -> Unit,
    onSaveItem: (OasisAutomation) -> Unit,
    onDeleteItem: (String) -> Unit,
    onToggleColorSchedule: (String, Boolean) -> Unit,
    onSaveColorSchedule: (OasisColorSchedule, Boolean) -> Unit,
    onDeleteColorSchedule: (String) -> Unit,
) {
    var editing by remember { mutableStateOf<OasisAutomation?>(null) }
    var isNew by remember { mutableStateOf(false) }
    var editingColor by remember { mutableStateOf<OasisColorSchedule?>(null) }
    var isNewColor by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Pause all schedules card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(CardSurface)
                .border(1.dp, if (paused) WarmGold.copy(alpha = 0.45f) else Hairline, RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(if (paused) "Warmth schedules paused" else "Warmth schedules active", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (paused) "Turn on to resume" else "Runs automatically on your lights",
                    color = TextSub,
                    fontSize = 12.sp,
                )
            }
            OasisSwitch(
                label = "Warmth schedules",
                checked = !paused,
                onChange = { onTogglePaused(!it) },
            )
        }

        if (automations.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(CardSurface)
                    .border(1.dp, Hairline, RoundedCornerShape(20.dp))
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("No scheduled automations yet", color = TextSub, fontSize = 14.sp)
            }
        } else {
            automations.forEach { auto ->
                val isOff = auto.brightness <= 0
                val tint = if (isOff) Color(0xFF4A4A56) else schKelvinColor(auto.temperature)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(CardSurface)
                        .border(
                            1.dp,
                            Hairline,
                            RoundedCornerShape(20.dp),
                        )
                        .clickable {
                            isNew = false
                            editing = auto
                        }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Warmth/Off indicator orb
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        tint.copy(alpha = if (auto.enabled) 0.9f else 0.28f),
                                        tint.copy(alpha = if (auto.enabled) 0.25f else 0.08f),
                                        Color.Transparent,
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(if (isOff) Color(0xFF2E2E36) else tint.copy(alpha = if (auto.enabled) 1f else 0.4f))
                        )
                    }

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            formatStartTime(auto.startTime),
                            color = if (auto.enabled && !paused) TextMain else TextSub,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val target = if (isOff) "Turn Off" else "${auto.brightness}% · ${auto.temperature} K"
                        Text(
                            "$target · ${formatFade(auto.fadeDuration)}",
                            color = TextSub,
                            fontSize = 12.sp,
                        )
                        Text(
                            if (paused) "Paused" else formatDays(auto.daysOfWeek),
                            color = TextSub,
                            fontSize = 11.sp,
                        )
                    }

                    OasisSwitch(
                        label = "Warmth schedule ${formatStartTime(auto.startTime)}",
                        checked = auto.enabled,
                        muted = paused,
                        onChange = { onToggleItem(auto.id, it) },
                    )
                }
            }
        }

        // Add Warmth Schedule button
        Button(
            onClick = {
                isNew = true
                editing = OasisAutomation(
                    id = UUID.randomUUID().toString(),
                    enabled = true,
                    startTime = AutomationStartTime(type = "fixed", minutes = 19 * 60),
                    daysOfWeek = 127,
                    brightness = 70,
                    temperature = 2400,
                    fadeDuration = 300,
                )
            },
            colors = ButtonDefaults.buttonColors(containerColor = CardElevated, contentColor = TextMain),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text("+ Add warmth schedule", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }

        // RGB Color Schedules section (runs on-device via RainMaker Schedule.Schedules)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Color schedules", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("${colorSchedules.size} of 10 used", color = TextSub, fontSize = 11.sp)
        }

        if (colorSchedules.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardSurface)
                    .border(1.dp, Hairline, RoundedCornerShape(18.dp))
                    .padding(vertical = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("No RGB color schedules yet", color = TextSub, fontSize = 13.sp)
            }
        } else {
            colorSchedules.forEach { cs ->
                val tint = Color(0xFF000000.toInt() or (cs.colorRgb and 0xFFFFFF))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(CardSurface)
                        .border(
                            1.dp,
                            Hairline,
                            RoundedCornerShape(20.dp),
                        )
                        .clickable {
                            isNewColor = false
                            editingColor = cs
                        }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        tint.copy(alpha = if (cs.enabled) 0.95f else 0.3f),
                                        tint.copy(alpha = if (cs.enabled) 0.25f else 0.08f),
                                        Color.Transparent,
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(tint.copy(alpha = if (cs.enabled) 1f else 0.4f))
                        )
                    }

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            formatStartTime(AutomationStartTime(type = "fixed", minutes = cs.minutes)),
                            color = if (cs.enabled) TextMain else TextSub,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "${cs.brightness}% · ${OasisConstants.formatHex(cs.colorRgb)}",
                            color = TextSub,
                            fontSize = 12.sp,
                        )
                        Text(
                            formatDays(cs.daysOfWeek),
                            color = TextSub,
                            fontSize = 11.sp,
                        )
                    }

                    OasisSwitch(
                        label = "Color schedule ${formatStartTime(AutomationStartTime(minutes = cs.minutes, type = "fixed"))}",
                        checked = cs.enabled,
                        onChange = { onToggleColorSchedule(cs.id, it) },
                    )
                }
            }
        }

        Button(
            onClick = {
                isNewColor = true
                val defaultRgb = savedColors.firstOrNull() ?: 0x2563EB
                val shortId = "c" + UUID.randomUUID().toString().replace("-", "").take(6)
                editingColor = OasisColorSchedule(
                    id = shortId,
                    enabled = true,
                    minutes = 20 * 60,
                    daysOfWeek = 127,
                    colorRgb = defaultRgb,
                    brightness = 80,
                )
            },
            enabled = colorSchedules.size < 10,
            colors = ButtonDefaults.buttonColors(containerColor = CardElevated, contentColor = TextMain),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .border(1.dp, Hairline, RoundedCornerShape(16.dp)),
        ) {
            Text("+ Add color schedule", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
    }

    editing?.let { initial ->
        ScheduleEditorSheet(
            initial = initial,
            isNew = isNew,
            onDismiss = { editing = null },
            onSave = { updated ->
                onSaveItem(updated)
                editing = null
            },
            onDelete = {
                onDeleteItem(initial.id)
                editing = null
            },
        )
    }

    editingColor?.let { initial ->
        ColorScheduleEditorSheet(
            initial = initial,
            isNew = isNewColor,
            savedColors = savedColors,
            onDismiss = { editingColor = null },
            onSave = { updated ->
                onSaveColorSchedule(updated, isNewColor)
                editingColor = null
            },
            onDelete = {
                onDeleteColorSchedule(initial.id)
                editingColor = null
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColorScheduleEditorSheet(
    initial: OasisColorSchedule,
    isNew: Boolean,
    savedColors: List<Int>,
    onDismiss: () -> Unit,
    onSave: (OasisColorSchedule) -> Unit,
    onDelete: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var minutes by remember(initial.id) { mutableIntStateOf(initial.minutes.coerceIn(0, 1439)) }
    var daysMask by remember(initial.id) { mutableIntStateOf(initial.daysOfWeek) }
    var brightness by remember(initial.id) { mutableIntStateOf(initial.brightness.coerceIn(1, 100)) }
    var colorRgb by remember(initial.id) { mutableIntStateOf(initial.colorRgb and 0xFFFFFF) }
    var hexText by remember(initial.id) { mutableStateOf(OasisConstants.formatHex(initial.colorRgb)) }

    val validHex = hexText.removePrefix("#").let { it.length == 6 && it.toIntOrNull(16) != null }
    val activeColor = Color(0xFF000000.toInt() or colorRgb)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardSurface,
        dragHandle = { SheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (isNew) "New color schedule" else "Edit color schedule",
                    color = TextMain,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (!isNew) {
                    TextButton(onClick = onDelete) {
                        Text("Delete", color = ErrorCoral, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            ScheduleTimeControls(minutes) { minutes = it }
            RepeatDays(daysMask) { daysMask = it }

            // Color selection (Saved Colors + Built-in Swatches + Hex)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Color", color = TextSub, fontSize = 12.sp)
                val swatches = (OasisConstants.COLOR_SWATCHES + savedColors.map {
                    ColorSwatch(OasisConstants.formatHex(it), it)
                }).distinctBy { it.rgb }
                ColorSwatchGrid(swatches, colorRgb) { rgb ->
                    colorRgb = rgb
                    hexText = OasisConstants.formatHex(rgb)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(activeColor)
                            .border(1.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                    )
                    OutlinedTextField(
                        value = hexText,
                        onValueChange = { raw ->
                            val filtered = "#" + raw.removePrefix("#").uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                            hexText = filtered
                            val clean = filtered.removePrefix("#")
                            if (clean.length == 6) {
                                clean.toIntOrNull(16)?.let { colorRgb = it }
                            }
                        },
                        label = { Text("Hex color") },
                        isError = !validHex,
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = WarmGold,
                            unfocusedBorderColor = TextSub,
                            focusedContainerColor = CardElevated,
                            unfocusedContainerColor = CardElevated,
                            focusedTextColor = TextMain,
                            unfocusedTextColor = TextMain,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Brightness
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Brightness", color = TextSub, fontSize = 12.sp)
                    Text("$brightness%", color = TextMain, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                LightSlider("Schedule brightness", brightness.toFloat(), 1f..100f) {
                    brightness = it.roundToInt().coerceIn(1, 100)
                }
            }

            Button(
                enabled = validHex,
                onClick = {
                    onSave(
                        initial.copy(
                            minutes = minutes,
                            daysOfWeek = daysMask,
                            colorRgb = colorRgb,
                            brightness = brightness,
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = WarmGold, contentColor = BgOled),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Text("Save color schedule", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleEditorSheet(
    initial: OasisAutomation,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (OasisAutomation) -> Unit,
    onDelete: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var triggerType by remember(initial.id) { mutableStateOf(initial.startTime.type) }
    var minutes by remember(initial.id) { mutableIntStateOf(initial.startTime.minutes.coerceIn(0, 1439)) }
    var offset by remember(initial.id) { mutableIntStateOf(initial.startTime.offset.coerceIn(-120, 120)) }
    var daysMask by remember(initial.id) { mutableIntStateOf(initial.daysOfWeek) }
    var brightness by remember(initial.id) { mutableIntStateOf(initial.brightness.coerceIn(0, 100)) }
    var temperature by remember(initial.id) { mutableIntStateOf(initial.temperature.coerceIn(1000, 4000)) }
    var fadeSec by remember(initial.id) { mutableIntStateOf(initial.fadeDuration) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardSurface,
        dragHandle = { SheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (isNew) "New warmth schedule" else "Edit warmth schedule",
                    color = TextMain,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (!isNew) {
                    TextButton(onClick = onDelete) {
                        Text("Delete", color = ErrorCoral, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            val triggers = listOf("fixed", "sunrise", "sunset")
            SegmentedControl(listOf("Time", "Sunrise", "Sunset"), triggers.indexOf(triggerType)) {
                triggerType = triggers[it]
            }

            if (triggerType == "fixed") {
                ScheduleTimeControls(minutes) { minutes = it }
            } else {
                val label = formatStartTime(AutomationStartTime(type = triggerType, offset = offset))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(CardElevated)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(label, color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    LightSlider("Offset from ${triggerType}", offset.toFloat(), -120f..120f) {
                        offset = (it / 5f).roundToInt() * 5
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("-2h", color = TextSub, fontSize = 11.sp)
                        Text("Exact", color = TextSub, fontSize = 11.sp)
                        Text("+2h", color = TextSub, fontSize = 11.sp)
                    }
                }
            }

            RepeatDays(daysMask) { daysMask = it }

            Column {
                ControlLabel("Brightness", if (brightness == 0) "Turn off (0%)" else "$brightness%")
                LightSlider("Schedule brightness", brightness.toFloat(), 0f..100f) {
                    brightness = it.roundToInt()
                }
            }
            if (brightness > 0) {
                KelvinSpectrumSlider(temperature) { temperature = it }
            }

            // Fade duration
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Fade duration", color = TextSub, fontSize = 12.sp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FADE_OPTIONS.forEach { (sec, lbl) ->
                        val active = fadeSec == sec
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) WarmGold.copy(alpha = 0.16f) else CardElevated)
                                .border(1.dp, if (active) WarmGold.copy(alpha = 0.55f) else Hairline, RoundedCornerShape(10.dp))
                                .selectable(selected = active, role = Role.RadioButton) { fadeSec = sec }
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                lbl,
                                color = if (active) WarmGold else TextSub,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }

            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            startTime = AutomationStartTime(
                                type = triggerType,
                                minutes = minutes,
                                offset = offset,
                            ),
                            daysOfWeek = daysMask,
                            brightness = brightness,
                            temperature = temperature,
                            fadeDuration = fadeSec,
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = WarmGold, contentColor = BgOled),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Text("Save warmth schedule", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun ScheduleTimeControls(minutes: Int, onChange: (Int) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(CardElevated).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            formatStartTime(AutomationStartTime(type = "fixed", minutes = minutes)),
            color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StepPill("\u221215m", "Subtract 15 minutes") { onChange((minutes + 1425) % 1440) }
            StepPill("+15m", "Add 15 minutes") { onChange((minutes + 15) % 1440) }
            StepPill(if (minutes >= 720) "Set AM" else "Set PM") { onChange((minutes + 720) % 1440) }
        }
        LightSlider("Schedule time", minutes.toFloat().coerceAtMost(1435f), 0f..1435f) {
            onChange((it / 5f).roundToInt() * 5)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Midnight", color = TextSub, fontSize = 11.sp)
            Text("5 min steps", color = TextSub, fontSize = 11.sp)
            Text("11:55 PM", color = TextSub, fontSize = 11.sp)
        }
    }
}

@Composable
private fun RepeatDays(daysMask: Int, onChange: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ControlLabel("Repeat", formatDays(daysMask))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DAY_LABELS.forEachIndexed { index, day ->
                val mask = 1 shl index
                val active = daysMask and mask != 0
                val shape = RoundedCornerShape(10.dp)
                Box(
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .clip(shape)
                        .background(if (active) WarmGold.copy(alpha = 0.16f) else CardElevated)
                        .border(1.dp, if (active) WarmGold.copy(alpha = 0.55f) else Hairline, shape)
                        .semantics { contentDescription = FULL_DAY_NAMES[index] }
                        .selectable(selected = active, role = Role.Checkbox) {
                            val updated = daysMask xor mask
                            if (updated != 0) onChange(updated)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(day, color = if (active) WarmGold else TextSub, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun StepPill(label: String, spokenLabel: String = label, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF282832))
            .semantics { contentDescription = spokenLabel }
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = TextMain, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}
