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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.local.oasislights.data.AutomationStartTime
import com.local.oasislights.data.OasisAutomation
import com.local.oasislights.data.OasisColorSchedule
import com.local.oasislights.data.OasisConstants
import java.util.UUID
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

private val SchBg = Color(0xFF070709)
private val SchCard = Color(0xFF131317)
private val SchElevated = Color(0xFF1A1A20)
private val SchHairline = Color(0xFF26262E)
private val SchText = Color(0xFFF6F6F8)
private val SchSub = Color(0xFFB0B0BC)
private val SchGold = Color(0xFFFFBF78)
private val SchCoral = Color(0xFFFF6B6B)

private val DAY_LABELS = listOf("S", "M", "T", "W", "T", "F", "S")
private val DAY_NAMES = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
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
    return (0..6).filter { (mask and (1 shl it)) != 0 }.joinToString(", ") { DAY_NAMES[it] }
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
                .background(SchCard)
                .border(1.dp, if (paused) SchGold.copy(alpha = 0.45f) else SchHairline, RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(if (paused) "Warmth schedules paused" else "Warmth schedules active", color = SchText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (paused) "Turn on to resume" else "Runs automatically on your lights",
                    color = SchSub,
                    fontSize = 12.sp,
                )
            }
            Switch(
                checked = !paused,
                onCheckedChange = { onTogglePaused(!it) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = SchBg,
                    checkedTrackColor = SchGold,
                    uncheckedThumbColor = SchSub,
                    uncheckedTrackColor = SchHairline,
                ),
            )
        }

        if (automations.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(SchCard)
                    .border(1.dp, SchHairline, RoundedCornerShape(20.dp))
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("No scheduled automations yet", color = SchSub, fontSize = 14.sp)
            }
        } else {
            automations.forEach { auto ->
                val isOff = auto.brightness <= 0
                val tint = if (isOff) Color(0xFF4A4A56) else schKelvinColor(auto.temperature)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(SchCard)
                        .border(
                            1.dp,
                            SchHairline,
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
                            color = if (auto.enabled && !paused) SchText else SchSub,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val target = if (isOff) "Turn Off" else "${auto.brightness}% · ${auto.temperature}K"
                        Text(
                            "$target · ${formatFade(auto.fadeDuration)}",
                            color = SchSub,
                            fontSize = 12.sp,
                        )
                        Text(
                            if (paused) "Paused" else formatDays(auto.daysOfWeek),
                            color = SchSub,
                            fontSize = 11.sp,
                        )
                    }

                    Switch(
                        checked = auto.enabled,
                        onCheckedChange = { onToggleItem(auto.id, it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = if (paused) SchSub else SchBg,
                            checkedTrackColor = if (paused) SchHairline else SchGold,
                            uncheckedThumbColor = SchSub,
                            uncheckedTrackColor = SchHairline,
                        ),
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
            colors = ButtonDefaults.buttonColors(containerColor = SchElevated, contentColor = SchText),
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
            Text("Color schedules", color = SchText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("${colorSchedules.size} of 10 used", color = SchSub, fontSize = 11.sp)
        }

        if (colorSchedules.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(SchCard)
                    .border(1.dp, SchHairline, RoundedCornerShape(18.dp))
                    .padding(vertical = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("No RGB color schedules yet", color = SchSub, fontSize = 13.sp)
            }
        } else {
            colorSchedules.forEach { cs ->
                val tint = Color(0xFF000000.toInt() or (cs.colorRgb and 0xFFFFFF))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(SchCard)
                        .border(
                            1.dp,
                            SchHairline,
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
                            color = if (cs.enabled) SchText else SchSub,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "${cs.brightness}% · ${OasisConstants.formatHex(cs.colorRgb)}",
                            color = SchSub,
                            fontSize = 12.sp,
                        )
                        Text(
                            formatDays(cs.daysOfWeek),
                            color = SchSub,
                            fontSize = 11.sp,
                        )
                    }

                    Switch(
                        checked = cs.enabled,
                        onCheckedChange = { onToggleColorSchedule(cs.id, it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SchBg,
                            checkedTrackColor = SchGold,
                            uncheckedThumbColor = SchSub,
                            uncheckedTrackColor = SchHairline,
                        ),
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
            colors = ButtonDefaults.buttonColors(containerColor = SchElevated, contentColor = SchText),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .border(1.dp, SchHairline, RoundedCornerShape(16.dp)),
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
        containerColor = Color(0xFF141419),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(SchHairline)
            )
        },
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
                    color = SchText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (!isNew) {
                    TextButton(onClick = onDelete) {
                        Text("Delete", color = SchCoral, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Time picker
            val h24 = minutes / 60
            val min = minutes % 60
            val isPm = h24 >= 12
            val h12 = when {
                h24 == 0 -> 12
                h24 > 12 -> h24 - 12
                else -> h24
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(SchElevated)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        String.format("%d:%02d %s", h12, min, if (isPm) "PM" else "AM"),
                        color = SchText,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StepPill("-15m") { minutes = (minutes - 15 + 1440) % 1440 }
                        StepPill("+15m") { minutes = (minutes + 15) % 1440 }
                        StepPill(if (isPm) "AM" else "PM") { minutes = (minutes + 720) % 1440 }
                    }
                }
                LightSlider("Schedule time", minutes.toFloat().coerceAtMost(1435f), 0f..1435f) {
                    minutes = ((it / 5f).roundToInt() * 5).coerceIn(0, 1435)
                }
            }

            // Repeat days
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Repeat", color = SchSub, fontSize = 12.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    DAY_LABELS.forEachIndexed { idx, lbl ->
                        val active = (daysMask and (1 shl idx)) != 0
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (active) SchGold else SchElevated)
                                .border(1.dp, if (active) Color.Transparent else SchHairline, CircleShape)
                                .clickable {
                                    val toggled = daysMask xor (1 shl idx)
                                    if (toggled != 0) daysMask = toggled
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(lbl, color = if (active) SchBg else SchSub, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Color selection (Saved Colors + Built-in Swatches + Hex)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Color", color = SchSub, fontSize = 12.sp)
                val allOptions = (savedColors + OasisConstants.COLOR_SWATCHES.map { it.rgb }).distinct()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    allOptions.forEach { rgb ->
                        val sel = (colorRgb and 0xFFFFFF) == (rgb and 0xFFFFFF)
                        val c = Color(0xFF000000.toInt() or rgb)
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(
                                    width = if (sel) 2.5.dp else 1.dp,
                                    color = if (sel) Color.White else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape,
                                )
                                .clickable {
                                    colorRgb = rgb
                                    hexText = OasisConstants.formatHex(rgb)
                                }
                        )
                    }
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
                            focusedBorderColor = SchGold,
                            unfocusedBorderColor = SchSub,
                            focusedContainerColor = SchElevated,
                            unfocusedContainerColor = SchElevated,
                            focusedTextColor = SchText,
                            unfocusedTextColor = SchText,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Brightness
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Brightness", color = SchSub, fontSize = 12.sp)
                    Text("$brightness%", color = SchText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
                colors = ButtonDefaults.buttonColors(containerColor = SchGold, contentColor = SchBg),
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
        containerColor = Color(0xFF141419),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(SchHairline)
            )
        },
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
                    if (isNew) "New Schedule" else "Edit Schedule",
                    color = SchText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (!isNew) {
                    TextButton(onClick = onDelete) {
                        Text("Delete", color = SchCoral, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Trigger type selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SchElevated)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf("fixed" to "Time", "sunrise" to "Sunrise", "sunset" to "Sunset").forEach { (key, label) ->
                    val sel = triggerType == key
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (sel) Color(0xFF2B2B34) else Color.Transparent)
                            .clickable { triggerType = key }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = if (sel) SchText else SchSub,
                            fontSize = 13.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }

            // Time or Solar Offset picker
            if (triggerType == "fixed") {
                val h24 = minutes / 60
                val min = minutes % 60
                val isPm = h24 >= 12
                val h12 = when {
                    h24 == 0 -> 12
                    h24 > 12 -> h24 - 12
                    else -> h24
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SchElevated)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            String.format("%d:%02d %s", h12, min, if (isPm) "PM" else "AM"),
                            color = SchText,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StepPill("-15m") { minutes = (minutes - 15 + 1440) % 1440 }
                            StepPill("+15m") { minutes = (minutes + 15) % 1440 }
                            StepPill(if (isPm) "AM" else "PM") { minutes = (minutes + 720) % 1440 }
                        }
                    }
                    Slider(
                        value = minutes.toFloat(),
                        onValueChange = { minutes = ((it / 5f).roundToInt() * 5).coerceIn(0, 1435) },
                        valueRange = 0f..1435f,
                        colors = SliderDefaults.colors(thumbColor = SchGold, activeTrackColor = SchGold),
                    )
                }
            } else {
                val label = formatStartTime(AutomationStartTime(type = triggerType, offset = offset))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SchElevated)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(label, color = SchText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Slider(
                        value = offset.toFloat(),
                        onValueChange = { offset = ((it / 5f).roundToInt() * 5).coerceIn(-120, 120) },
                        valueRange = -120f..120f,
                        colors = SliderDefaults.colors(thumbColor = SchGold, activeTrackColor = SchGold),
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("-2h", color = SchSub, fontSize = 11.sp)
                        Text("Exact", color = SchSub, fontSize = 11.sp)
                        Text("+2h", color = SchSub, fontSize = 11.sp)
                    }
                }
            }

            // Days of week (Sun = bit 0 .. Sat = bit 6)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Repeat", color = SchSub, fontSize = 12.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    DAY_LABELS.forEachIndexed { idx, lbl ->
                        val active = (daysMask and (1 shl idx)) != 0
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (active) SchGold else SchElevated)
                                .border(1.dp, if (active) Color.Transparent else SchHairline, CircleShape)
                                .clickable {
                                    val toggled = daysMask xor (1 shl idx)
                                    if (toggled != 0) daysMask = toggled
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                lbl,
                                color = if (active) SchBg else SchSub,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            // Brightness (0 = Turn Off)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Brightness", color = SchSub, fontSize = 12.sp)
                    Text(
                        if (brightness == 0) "Turn Off (0%)" else "$brightness%",
                        color = SchText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Slider(
                    value = brightness.toFloat(),
                    onValueChange = { brightness = it.roundToInt().coerceIn(0, 100) },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(thumbColor = SchGold, activeTrackColor = SchGold),
                )
            }

            // Warmth (when turning on)
            if (brightness > 0) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Warmth", color = SchSub, fontSize = 12.sp)
                        Text("${temperature}K", color = SchText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Slider(
                        value = temperature.toFloat(),
                        onValueChange = { temperature = ((it / 100f).roundToInt() * 100).coerceIn(1000, 4000) },
                        valueRange = 1000f..4000f,
                        colors = SliderDefaults.colors(
                            thumbColor = schKelvinColor(temperature),
                            activeTrackColor = schKelvinColor(temperature),
                        ),
                    )
                }
            }

            // Fade duration
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Fade Duration", color = SchSub, fontSize = 12.sp)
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
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) SchGold.copy(alpha = 0.22f) else SchElevated)
                                .border(1.dp, if (active) SchGold else SchHairline, RoundedCornerShape(999.dp))
                                .clickable { fadeSec = sec }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                lbl,
                                color = if (active) SchText else SchSub,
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
                colors = ButtonDefaults.buttonColors(containerColor = SchGold, contentColor = SchBg),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Text("Save Schedule", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun StepPill(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xFF282832))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, color = SchText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}
