package com.local.oasislights.ui

import com.local.oasislights.data.occursOnOffset
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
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
import com.local.oasislights.data.AutomationStartTime
import com.local.oasislights.data.OasisAutomation
import com.local.oasislights.data.OasisColorSchedule
import com.local.oasislights.data.OasisConstants
import java.util.UUID
import kotlin.math.abs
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
            String.format(java.util.Locale.US, "%d:%02d %s", h12, m, ampm)
        }
    }
}

private fun formatDays(mask: Int, allowOnce: Boolean = false): String {
    if (mask == 127) return "Every day"
    if (mask == 0) return if (allowOnce) "Once" else "No days"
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

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ScheduleHighlight(automations, colorSchedules, paused)
        // Pause only warmth schedules
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(CardSurface)
                .border(1.dp, if (paused) WarmGold.copy(alpha = 0.45f) else Hairline, RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(if (paused) "Warmth schedules paused" else "Warmth schedules active", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (paused) "Turn on to resume" else "Pause warmth without affecting color",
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
                    .padding(horizontal = 14.dp, vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("No scheduled automations yet", textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = TextSub, fontSize = 14.sp)
            }
        } else {
            automations.forEach { auto ->
                val isOff = auto.brightness <= 0
                val tint = if (isOff) Color(0xFF4A4A56) else kelvinToComposeColor(auto.temperature)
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
                        .padding(horizontal = 14.dp, vertical = 10.dp),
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
                .heightIn(min = 48.dp)
                .border(1.dp, Hairline, RoundedCornerShape(16.dp)),
        ) {
            Text("+ Add warmth schedule", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }

        // RGB Color Schedules section (runs on-device via RainMaker Schedule.Schedules)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Color schedules", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("On bulbs · ${colorSchedules.size}/10", color = TextSub, fontSize = 11.sp)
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
                Text("No RGB color schedules yet", textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = TextSub, fontSize = 13.sp)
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
                        .padding(horizontal = 14.dp, vertical = 10.dp),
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
                            formatDays(cs.daysOfWeek, allowOnce = true),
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
                .heightIn(min = 48.dp)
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

@Composable
private fun DeleteScheduleButton(kind: String, summary: String, onDelete: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    TextButton(onClick = { confirming = true }) {
        Text("Delete", color = ErrorCoral, fontWeight = FontWeight.SemiBold)
    }
    if (confirming) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Delete $kind schedule?") },
            text = { Text(summary) },
            confirmButton = {
                TextButton(onClick = { confirming = false; onDelete() }) { Text("Delete", color = ErrorCoral) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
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

    val validHex = hexText.removePrefix("#").let { it.length == 6 && it.all { digit -> digit in "0123456789ABCDEF" } }
    val activeColor = Color(0xFF000000.toInt() or colorRgb)

    ModalBottomSheet(
        modifier = Modifier.statusBarsPadding(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardSurface,
        dragHandle = { SheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                    modifier = Modifier.weight(1f),
                    fontWeight = FontWeight.Bold,
                )
                if (!isNew) {
                    val time = formatStartTime(AutomationStartTime("fixed", initial.minutes))
                    DeleteScheduleButton(
                        "color",
                        "$time · ${formatDays(initial.daysOfWeek, allowOnce = true)}\n${OasisConstants.formatHex(initial.colorRgb)} · ${initial.brightness}%",
                        onDelete,
                    )
                }
            }

            ScheduleTimeControls(minutes) { minutes = it }
            RepeatDays(daysMask, allowOnce = true) { daysMask = it }

            // Color selection (Saved Colors + Built-in Swatches + Hex)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ControlLabel("Color", "Instant · No fade")
                fun selectColor(rgb: Int) {
                    colorRgb = rgb
                    hexText = OasisConstants.formatHex(rgb)
                }
                ColorSwatchGrid(OasisConstants.COLOR_SWATCHES, colorRgb, ::selectColor)
                SavedColorChoices(savedColors, colorRgb, ::selectColor)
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
                            val filtered = raw.trim().uppercase()
                            hexText = filtered
                            val clean = filtered.removePrefix("#")
                            if (clean.length == 6 && clean.all { it in "0123456789ABCDEF" }) {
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
                    .heightIn(min = 50.dp),
            ) {
                Text("Save color schedule", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
        modifier = Modifier.statusBarsPadding(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardSurface,
        dragHandle = { SheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                    modifier = Modifier.weight(1f),
                    fontWeight = FontWeight.Bold,
                )
                if (!isNew) {
                    val target = if (initial.brightness == 0) "Lights off" else "${initial.temperature} K · ${initial.brightness}%"
                    DeleteScheduleButton(
                        "warmth",
                        "${formatStartTime(initial.startTime)} · ${formatDays(initial.daysOfWeek)}\n$target · ${formatFade(initial.fadeDuration)}",
                        onDelete,
                    )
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
                KelvinSpectrumSlider(temperature, live = false) { temperature = it }
            }

            // Fade duration
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Fade duration", color = TextSub, fontSize = 12.sp)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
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
                                .padding(horizontal = 10.dp),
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
                    .heightIn(min = 50.dp),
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
private fun RepeatDays(daysMask: Int, allowOnce: Boolean = false, onChange: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (allowOnce) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ControlLabel("Repeat", formatDays(daysMask, true)) }
                TextButton(onClick = { onChange(if (daysMask == 0) 127 else 0) }) {
                    Text(if (daysMask == 0) "Every day" else "Run once", color = WarmGold)
                }
            }
        } else {
            ControlLabel("Repeat", formatDays(daysMask))
        }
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
                            if (allowOnce || updated != 0) onChange(updated)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f) day.take(2) else day, color = if (active) WarmGold else TextSub, fontSize = 11.sp)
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
            .background(Hairline)
            .semantics { contentDescription = spokenLabel }
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = TextMain, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}


private data class TimedEvent(val minutes: Int, val days: Int, val detail: String, val tint: Color)

@Composable
private fun ScheduleHighlight(warmth: List<OasisAutomation>, colors: List<OasisColorSchedule>, paused: Boolean) {
    val now by androidx.compose.runtime.produceState(java.time.LocalDateTime.now()) {
        while (true) {
            value = java.time.LocalDateTime.now()
            kotlinx.coroutines.delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    val active = warmth.filter { !paused && it.enabled && it.daysOfWeek != 0 }
    val events = active.filter { it.startTime.type == "fixed" }.map {
        TimedEvent(it.startTime.minutes, it.daysOfWeek,
            if (it.brightness == 0) "Lights off" else "${it.temperature} K · ${it.brightness}%",
            if (it.brightness == 0) TextSub else kelvinToComposeColor(it.temperature))
    } + colors.filter { it.enabled }.map {
        TimedEvent(it.minutes, it.daysOfWeek, "${OasisConstants.formatHex(it.colorRgb)} · ${it.brightness}%",
            Color(0xFF000000.toInt() or it.colorRgb))
    }
    val next = (0..7).firstNotNullOfOrNull { offset ->
        events.filter { occursOnOffset(it.days, it.minutes, now.hour * 60 + now.minute, now.dayOfWeek.value, offset) }
            .minByOrNull { it.minutes }?.let { offset to it }
    }
    // The cloud resolves sunrise/sunset. Never guess their order relative to local clock times.
    val solar = active.filter { it.startTime.type != "fixed" }
    if (next == null && solar.isEmpty()) return
    val day = when (val offset = next?.first) {
        null -> "Sun-based schedules"
        0 -> "Next timed event · Today"
        1 -> "Next timed event · Tomorrow"
        else -> "Next timed event · ${FULL_DAY_NAMES[(now.dayOfWeek.value + offset) % 7]}"
    }
    val tint = next?.second?.tint ?: WarmGold
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
        .background(Brush.horizontalGradient(listOf(CardSurface, tint.copy(alpha = .33f))))
        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(day, color = WarmGold, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(next?.let { formatStartTime(AutomationStartTime("fixed", it.second.minutes)) }
            ?: formatStartTime(solar.first().startTime), color = TextMain, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(next?.second?.detail ?: formatDays(solar.first().daysOfWeek), color = TextMain, fontSize = 15.sp)
        if (solar.isNotEmpty() && next != null) Text("Sun-based schedules run separately", color = TextMain, fontSize = 13.sp)
    }
}
