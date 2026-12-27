package com.local.oasislights.ui

import androidx.compose.material3.NavigationBarItem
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import com.local.oasislights.data.CommandHistory
import androidx.compose.material3.AlertDialog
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

internal val BgOled = Color(0xFF111113)
internal val CardSurface = Color(0xFF201E20)
internal val CardElevated = Color(0xFF2C282A)
internal val Hairline = Color(0xFF393335)
internal val TextMain = Color(0xFFFFF7EF)
internal val TextSub = Color(0xFFC2BABB)
internal val WarmGold = Color(0xFFFFC28B)
internal val ErrorCoral = Color(0xFFFF6B6B)

internal fun kelvinToComposeColor(kelvin: Int): Color {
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
    val pattern = Regex("^(.+?)[- ](?:ambient|bulb)(?=[- 0-9]|$)", RegexOption.IGNORE_CASE)
    val prefixes = lights.map { light ->
        pattern.find(light.name)?.groupValues?.get(1)?.trim() ?: return "Your lights"
    }.distinct()
    return if (prefixes.size == 1) prefixes.first() else "Your lights"
}

private fun shortBulbName(name: String, roomPrefix: String? = null): String {
    var cleaned = name
    if (!roomPrefix.isNullOrBlank()) {
        cleaned = cleaned.replace(Regex("^${Regex.escape(roomPrefix)}[- ]?", RegexOption.IGNORE_CASE), "")
    }
    return cleaned
        .replace(Regex("^ambient[- ]?", RegexOption.IGNORE_CASE), "Bulb ")
        .trim()
        .ifEmpty { name }
}

@Composable
fun OasisRoot(vm: OasisViewModel) {
    val ui by vm.state.collectAsState()
    MaterialTheme(colorScheme = darkColorScheme(
        primary = WarmGold, onPrimary = BgOled, background = BgOled, surface = CardSurface,
        surfaceContainer = CardSurface, surfaceContainerHigh = CardElevated, onSurface = TextMain,
        onSurfaceVariant = TextSub, error = ErrorCoral, outline = TextSub,
    )) {
    Surface(modifier = Modifier.fillMaxSize(), color = BgOled) {
        if (ui.restoring) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                androidx.compose.material3.CircularProgressIndicator(color = WarmGold)
            }
        } else if (!ui.signedIn) {
            LoginScreen(ui = ui, onLogin = vm::login, onOAuth = vm::startOAuth)
        } else {
            DashboardScreen(vm = vm, ui = ui)
        }
    }
}

}

@Composable
private fun AfterglowInfo(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var notices by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (notices) "Third-party notices" else "About Afterglow") },
        text = {
            if (notices) {
                val licenses = remember(context) {
                    context.assets.open("THIRD_PARTY_NOTICES.txt").bufferedReader().use { it.readText() }
                }
                Text(licenses, modifier = Modifier.verticalScroll(rememberScrollState()))
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Afterglow is independent. It is not affiliated with, sponsored by or endorsed by Oasis or Mixtiles.")
                    Text("Sign-in uses the Oasis cloud. Afterglow stores session tokens on this device. Use only accounts and lights you own or are authorized to control.")
                    Text("This unofficial connection may change or stop working. Use at your own risk. To the extent permitted by law, the developer disclaims liability for damage, account issues or loss of service.")
                    TextButton(onClick = {
                        val url = android.net.Uri.parse("https://heyoasis.com/en/terms")
                        try {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, url))
                        } catch (_: android.content.ActivityNotFoundException) {
                            android.widget.Toast.makeText(context, url.toString(), android.widget.Toast.LENGTH_LONG).show()
                        }
                    }) { Text("Oasis terms of service", color = WarmGold) }
                    TextButton(onClick = { notices = true }) { Text("Third-party notices", color = WarmGold) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (notices) notices = false else onDismiss() }) {
                Text(if (notices) "Back" else "Done", color = WarmGold)
            }
        },
    )
}

@Composable
private fun LoginScreen(
    ui: OasisUiState,
    onLogin: (String, String) -> Unit,
    onOAuth: (String, (String) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    var showInfo by remember { mutableStateOf(false) }
    if (showInfo) AfterglowInfo { showInfo = false }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    fun launchOAuth(provider: String) {
        onOAuth(provider) { url ->
            try {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
            } catch (_: android.content.ActivityNotFoundException) {
                android.widget.Toast.makeText(context, "No browser found for sign-in", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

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
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 16.dp),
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
            Text(stringResource(R.string.app_name), color = TextMain, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "Afterglow is an independent app. Oasis and Mixtiles do not make or endorse it. " +
                    "When you sign in, Afterglow sends your credentials to the Oasis cloud.",
                color = TextSub,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
            TextButton(
                onClick = { showInfo = true },
                contentPadding = PaddingValues(horizontal = 0.dp),
            ) { Text("Privacy, risks and terms", color = WarmGold) }
            Spacer(Modifier.height(12.dp))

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
                    Text("Sign in", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.weight(1f).height(1.dp).background(Hairline))
                Text("or", color = TextSub, fontSize = 13.sp)
                Box(Modifier.weight(1f).height(1.dp).background(Hairline))
            }
            Spacer(Modifier.height(18.dp))

            Button(
                onClick = { launchOAuth(com.local.oasislights.data.OasisOAuth.PROVIDER_GOOGLE) },
                enabled = !ui.loading,
                colors = ButtonDefaults.buttonColors(containerColor = CardSurface, contentColor = TextMain),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .border(1.dp, Hairline, RoundedCornerShape(14.dp)),
            ) {
                Text("Continue with Google", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { launchOAuth(com.local.oasislights.data.OasisOAuth.PROVIDER_APPLE) },
                enabled = !ui.loading,
                colors = ButtonDefaults.buttonColors(containerColor = CardSurface, contentColor = TextMain),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .border(1.dp, Hairline, RoundedCornerShape(14.dp)),
            ) {
                Text("Continue with Apple", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DashboardScreen(vm: OasisViewModel, ui: OasisUiState) {
    var selectedLightId by remember { mutableStateOf<String?>(null) }
    var mainTab by remember { mutableIntStateOf(0) } // 0 = Lights, 1 = Schedules
    var roomTab by remember { mutableIntStateOf(0) } // 0 = Lights, 1 = Color editor
    val activeLight = ui.lights.firstOrNull { it.id == selectedLightId }
    val savedColorUndo = remember { SnackbarHostState() }
    val lightsScroll = rememberScrollState()
    val scheduleScroll = rememberScrollState()
    val dashboardScroll = if (mainTab == 0) lightsScroll else scheduleScroll
    BackHandler(activeLight == null && (mainTab != 0 || roomTab != 0)) {
        if (mainTab != 0) mainTab = 0 else roomTab = 0
    }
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

    val warning = ui.error ?: ui.connectionWarning
    val anyOn = ui.lights.any { it.power }
    val onLights = ui.lights.filter { it.power }
    val refLights = onLights.ifEmpty { ui.lights }
    val avgB = if (refLights.isNotEmpty()) refLights.map { it.brightness }.average().roundToInt() else 80
    val avgK = if (refLights.isNotEmpty()) ((refLights.map { it.kelvin }.average() / 100.0).roundToInt() * 100) else 2800
    val colorLights = onLights.mapNotNull { it.colorRgb }
    val roomColorRgb = if (colorLights.size == onLights.size) colorLights.distinct().singleOrNull() else null

    if (roomTab == 1 && ui.lights.isNotEmpty()) {
        Box(Modifier.fillMaxSize().background(BgOled).statusBarsPadding().navigationBarsPadding().imePadding()) {
            ColorEditor(
                title = inferRoomTitle(ui.lights), currentRgb = roomColorRgb,
                onCount = onLights.size, roomCount = ui.lights.size, ui = ui,
                undo = savedColorUndo, onBack = { roomTab = 0 },
                onSaveColor = vm::saveCustomColor, onRemoveSavedColor = ::removeSavedColor,
            ) { rgb, all -> vm.setAllColor(rgb, immediate = true, includeOff = all) }
        }
        return
    }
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                        if (mainTab == 0) roomTitle else "Schedules",
                        color = TextMain,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp,
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val onlineCount = ui.lights.count { it.online }
                        val statusColor = when {
                            ui.connectionWarning != null -> ErrorCoral
                            onlineCount > 0 -> Color(0xFF34D399)
                            ui.lights.isNotEmpty() || warning != null -> ErrorCoral
                            else -> TextSub
                        }
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        val status = when {
                            ui.connectionWarning != null && ui.lights.isNotEmpty() -> "Showing last known status"
                            ui.lights.isNotEmpty() && mainTab == 1 -> roomTitle
                            ui.lights.isNotEmpty() -> "${onLights.size} on · $onlineCount/${ui.lights.size} online"
                            ui.loading -> "Loading lights"
                            warning != null -> "Lights unavailable"
                            else -> "No lights"
                        }
                        Text(status, color = TextSub, fontSize = 12.sp)
                    }
                }
                if (mainTab == 0 && ui.lights.isNotEmpty()) {
                    androidx.compose.material3.FilledTonalButton(
                        onClick = { vm.setAllPower(!anyOn) },
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = CardElevated, contentColor = WarmGold),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) { Text(if (anyOn) "All off" else "All on") }
                }
                var menuOpen by remember { mutableStateOf(false) }
                var showInfo by remember { mutableStateOf(false) }
                var history by remember { mutableStateOf<String?>(null) }
                history?.let { recent ->
                    AlertDialog(
                        onDismissRequest = { history = null },
                        title = { Text("Recent activity") },
                        text = {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                Text("Last 40 events on this phone, newest first. A cloud response doesn't guarantee a light changed.")
                                Spacer(Modifier.height(12.dp))
                                Text(recent.ifEmpty { "No activity yet." }, fontSize = 13.sp)
                            }
                        },
                        confirmButton = { TextButton(onClick = { history = null }) { Text("Close") } },
                    )
                }
                if (showInfo) AfterglowInfo { showInfo = false }
                Box {
                    TextButton(onClick = { menuOpen = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("•••", color = TextSub, modifier = Modifier.semantics { contentDescription = "More" }) }
                    DropdownMenu(shape = RoundedCornerShape(16.dp), expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Refresh lights") }, onClick = { menuOpen = false; vm.refresh() })
                        DropdownMenuItem(text = { Text("Recent activity") }, onClick = {
                            menuOpen = false
                            history = CommandHistory.snapshot()
                        })
                        DropdownMenuItem(text = { Text("About Afterglow") }, onClick = {
                            menuOpen = false
                            showInfo = true
                        })
                        DropdownMenuItem(text = { Text("Sign out") }, onClick = { menuOpen = false; vm.signOut() })
                    }
                }
            }

            if (warning != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ErrorCoral.copy(alpha = 0.14f))
                        .border(1.dp, ErrorCoral.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(warning, color = ErrorCoral, fontSize = 13.sp)
                }
            }

            if (mainTab == 1 && ui.lights.isNotEmpty()) {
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
                    val scopeLabel = when {
                        !anyOn -> "Adjusting turns on all lights"
                        onLights.size == 1 -> "Adjusts 1 light"
                        onLights.map { it.brightness }.distinct().size > 1 -> "Average · ${onLights.size} lights"
                        else -> "Adjusts ${onLights.size} lights"
                    }
                    RoomDial(avgB, scopeLabel, lightDisplayColor(true, avgK, roomColorRgb), vm::setAllBrightness)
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
                        LightingHeader(roomColorRgb, colorLights.isNotEmpty()) { roomTab = 1 }

                        KelvinSpectrumSlider(
                            kelvin = avgK,
                            onChange = { vm.setAllKelvin(it, immediate = false) },
                        )
                        WarmthPresetStrip(
                            selectedKelvin = if (anyOn && colorLights.isEmpty() && onLights.all { it.kelvin == avgK }) avgK else null,
                            onSelect = { vm.setAllKelvin(it, immediate = true) },
                        )
                    }
                }

                // Individual Bulbs 2x2 Grid
                if (ui.lights.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Individual lights", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("Tap to adjust", color = TextSub, fontSize = 13.sp)
                    }

                    val tileRoomPrefix = remember(ui.lights) {
                        inferRoomTitle(ui.lights).takeIf { it != "Your lights" }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val columns = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f) 1 else 2
                        ui.lights.chunked(columns).forEach { pair ->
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
                                if (pair.size < columns) {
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
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val message = when {
                                warning != null -> "Could not load your lights."
                                mainTab == 1 -> "Connect a bulb before creating a schedule."
                                else -> "No bulbs found"
                            }
                            Text(message, color = TextSub, fontSize = 14.sp)
                            TextButton(onClick = { vm.refresh() }) { Text("Refresh lights") }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }

        if (activeLight == null) {
            SavedColorUndoHost(savedColorUndo)
        }
        androidx.compose.material3.NavigationBar(containerColor = CardSurface,
            windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)) {
            listOf("Lights", "Schedules").forEachIndexed { index, title ->
                NavigationBarItem(
                    selected = mainTab == index,
                    onClick = { mainTab = index },
                    icon = { NavMark(index == 1, mainTab == index) },
                    label = { Text(title, color = if (mainTab == index) WarmGold else TextSub) },
                    colors = androidx.compose.material3.NavigationBarItemDefaults.colors(indicatorColor = CardElevated),
                )
            }
        }
    }

    // Individual Bulb Bottom Sheet
    if (activeLight != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var bulbTab by remember(activeLight.id) { mutableIntStateOf(0) }

        ModalBottomSheet(
            modifier = Modifier.statusBarsPadding(),
            onDismissRequest = { if (bulbTab == 1) bulbTab = 0 else selectedLightId = null },
            sheetState = sheetState,
            containerColor = CardSurface,
            dragHandle = { SheetHandle() },
        ) {
            if (bulbTab == 1) {
                Box(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
                    ColorEditor(
                        title = shortBulbName(activeLight.name, inferRoomTitle(ui.lights)),
                        currentRgb = activeLight.colorRgb, onCount = if (activeLight.power) 1 else 0,
                        ui = ui, undo = savedColorUndo, onBack = { bulbTab = 0 },
                        onSaveColor = vm::saveCustomColor, onRemoveSavedColor = ::removeSavedColor,
                    ) { rgb, _ -> vm.setLightColor(activeLight, rgb, immediate = true) }
                }
                return@ModalBottomSheet
            }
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

                    (ui.error ?: ui.connectionWarning)?.let { Text(it, color = ErrorCoral, fontSize = 13.sp) }
                    BrightnessBar(
                        brightness = activeLight.brightness,
                        onChange = { vm.setLightBrightness(activeLight, it) },
                    )

                    LightingHeader(activeLight.colorRgb, activeLight.colorRgb != null) { bulbTab = 1 }

                    KelvinSpectrumSlider(
                        kelvin = activeLight.kelvin,
                        onChange = { vm.setLightKelvin(activeLight, it, immediate = false) },
                    )
                    WarmthPresetStrip(
                        selectedKelvin = if (activeLight.power && activeLight.colorRgb == null) activeLight.kelvin else null,
                        onSelect = { vm.setLightKelvin(activeLight, it, immediate = true) },
                    )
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
private fun LightingHeader(rgb: Int?, hasColor: Boolean, openColor: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Warmth", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 17.sp,
            modifier = Modifier.weight(1f))
        androidx.compose.material3.FilledTonalButton(
            onClick = openColor,
            contentPadding = PaddingValues(horizontal = 14.dp),
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = CardElevated, contentColor = TextMain),
        ) {
            val brush = if (rgb == null) Brush.sweepGradient(listOf(
                Color(0xFFFF7972), Color(0xFFFFCF75), Color(0xFF64D8CA), Color(0xFF9677FF), Color(0xFFFF7972)
            )) else androidx.compose.ui.graphics.SolidColor(Color(0xFF000000.toInt() or rgb))
            Box(Modifier.size(17.dp).clip(CircleShape).background(brush))
            Spacer(Modifier.width(8.dp))
            Text(if (hasColor && rgb == null) "Mixed color" else "Color")
            Icon(painterResource(R.drawable.ic_chevron_down), "Edit color", Modifier.size(16.dp).rotate(-90f))
        }
    }
}

@Composable
private fun BrightnessBar(brightness: Int, onChange: (Int) -> Unit) {
    Column {
        ControlLabel("Brightness · Live", "$brightness%")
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
            .background(BgOled)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { idx, label ->
            val isSel = selected == idx
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (isSel) Color(0xFF413A3D) else Color.Transparent)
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
internal fun KelvinSpectrumSlider(kelvin: Int, live: Boolean = true, onChange: (Int) -> Unit) {
    Column {
        ControlLabel(if (live) "Temperature · Live" else "Temperature", "${kelvin} K")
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

private class ColorDraft(initial: Int?) {
    var draft by mutableIntStateOf(initial ?: 0x2563EB)
    var hexInput by mutableStateOf(OasisConstants.formatHex(draft))
    var requested by mutableStateOf<Int?>(null)
    var includeOff by mutableStateOf(false)
    val valid get() = hexInput.removePrefix("#").let { it.length == 6 && it.all { c -> c in "0123456789ABCDEF" } }

    fun update(rgb: Int) {
        draft = rgb and 0xFFFFFF
        hexInput = OasisConstants.formatHex(draft)
        requested = null
    }
}

@Composable
private fun ColorEditor(
    title: String,
    currentRgb: Int?,
    onCount: Int,
    roomCount: Int = 0,
    ui: OasisUiState,
    undo: SnackbarHostState,
    onBack: () -> Unit,
    onSaveColor: (Int) -> Unit,
    onRemoveSavedColor: (Int) -> Unit,
    send: (Int, Boolean) -> Unit,
) {
    val editor = remember { ColorDraft(currentRgb) }
    val focus = LocalFocusManager.current
    val mixed = onCount in 1 until roomCount
    val all = onCount == 0 || (mixed && editor.includeOff)
    val scopeLabel = when {
        roomCount == 0 -> if (onCount == 0) "Turns on $title" else title
        all && roomCount > 1 -> "Turn on all $roomCount lights"
        all -> "Turn on 1 light"
        onCount == roomCount -> title
        else -> "Already on ($onCount)"
    }
    LaunchedEffect(onCount, roomCount) { editor.includeOff = false }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_chevron_down), "Back", Modifier.size(23.dp).rotate(90f), tint = TextMain)
            }
            Text("Color", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 22.sp)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                if (mixed) {
                    Box {
                        var expanded by remember { mutableStateOf(false) }
                        TextButton(onClick = { expanded = true }) {
                            Text(scopeLabel, color = WarmGold, modifier = Modifier.weight(1f, fill = false))
                            Icon(painterResource(R.drawable.ic_chevron_down), "Choose lights", Modifier.size(16.dp), tint = WarmGold)
                        }
                        DropdownMenu(shape = RoundedCornerShape(16.dp), expanded = expanded, onDismissRequest = { expanded = false }) {
                            listOf("Already on ($onCount)", "Turn on all $roomCount lights").forEachIndexed { i, text ->
                                val active = editor.includeOff == (i == 1)
                                DropdownMenuItem(
                                    text = { Text(text, color = if (active) WarmGold else TextMain) },
                                    trailingIcon = { if (active) Text("✓", color = WarmGold) },
                                    modifier = Modifier.semantics { selected = active },
                                    onClick = {
                                        editor.includeOff = i == 1
                                        editor.requested = null
                                        expanded = false
                                    },
                                )
                            }
                        }
                    }
                } else Text(scopeLabel, color = TextSub, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        (ui.error ?: ui.connectionWarning)?.let { Text(it, color = ErrorCoral, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp)) }
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxWidth().weight(1f).drawWithContent {
            drawContent()
            if (scroll.canScrollForward) {
                val start = (size.height - 18.dp.toPx()).coerceAtLeast(0f)
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, BgOled), start, size.height),
                    Offset(0f, start), Size(size.width, size.height - start))
            }
        }.verticalScroll(scroll).padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 14.dp)) {
            InlineColorPad(editor, currentRgb, ui.savedColors, onSaveColor, onRemoveSavedColor)
        }
        Row(
            Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp, bottom = 12.dp)
                .clip(CircleShape).background(CardSurface).border(1.dp, Hairline, CircleShape)
                .padding(start = 16.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(Color(0xFF000000.toInt() or editor.draft))
                .border(1.dp, TextMain.copy(alpha = .28f), CircleShape))
            Spacer(Modifier.width(9.dp))
            Text(if (editor.valid) OasisConstants.formatHex(editor.draft) else "Invalid",
                fontFamily = FontFamily.Monospace, color = TextMain, fontSize = 14.sp)
            Spacer(Modifier.width(18.dp))
            Button(
                onClick = {
                    focus.clearFocus()
                    editor.requested = editor.draft
                    send(editor.draft, all)
                },
                enabled = editor.valid,
                modifier = Modifier.heightIn(min = 48.dp),
                elevation = null,
                colors = ButtonDefaults.buttonColors(containerColor = WarmGold, contentColor = BgOled,
                    disabledContainerColor = CardElevated, disabledContentColor = TextSub),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                shape = CircleShape,
            ) {
                Text("Apply", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
        }
        SavedColorUndoHost(undo)
    }
}

@Composable
private fun InlineColorPad(
    editor: ColorDraft,
    currentRgb: Int?,
    savedColors: List<Int>,
    onSaveColor: (Int) -> Unit,
    onRemoveSavedColor: (Int) -> Unit,
) = with(editor) {
    val applied = requested == currentRgb && draft == currentRgb
    val hsv = FloatArray(3).also { AndroidColor.colorToHSV(0xFF000000.toInt() or draft, it) }
    // Keep hue meaningful at zero saturation so white can be tinted again.
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    val focus = LocalFocusManager.current
    val height = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
    val compact = with(androidx.compose.ui.platform.LocalDensity.current) { height.toDp() < 660.dp }
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 16.dp)) {
        val preview = Color(0xFF000000.toInt() or draft)

        Box(Modifier.fillMaxWidth().heightIn(min = if (compact) 76.dp else 122.dp).clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(preview.copy(alpha = .45f), preview)))
            .padding(12.dp)) {
            Text(if (applied) "Color update requested" else "Not yet applied",
                color = Color.White, fontSize = 13.sp,
                modifier = Modifier.background(Color.Black.copy(alpha = .64f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp))
        }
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
        val hexField: @Composable (Modifier) -> Unit = { fieldModifier ->
            OutlinedTextField(value = hexInput, onValueChange = { raw ->
                hexInput = raw.trim().uppercase()
                hexInput.removePrefix("#").takeIf { it.length == 6 && it.all { digit -> digit in "0123456789ABCDEF" } }?.toIntOrNull(16)?.let {
                    draft = it
                    val changedHsv = FloatArray(3).also { v -> AndroidColor.colorToHSV(0xFF000000.toInt() or it, v) }
                    hue = changedHsv[0]
                }
                requested = null
            }, label = { Text("Hex color") }, singleLine = true, isError = !valid,
                supportingText = if (!valid) { { Text("Enter six hexadecimal digits") } } else null,
                textStyle = androidx.compose.ui.text.TextStyle(color = TextMain, fontFamily = FontFamily.Monospace, fontSize = 15.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                shape = RoundedCornerShape(12.dp), modifier = fieldModifier)
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val save: @Composable () -> Unit = {
                TextButton(onClick = { onSaveColor(draft) }, enabled = valid) { Text("Save color") }
            }
            if (maxWidth < 250.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale) {
                Column { hexField(Modifier.fillMaxWidth()); save() }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    hexField(Modifier.weight(1f))
                    save()
                }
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
    val columns = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f) 2 else 4
    Column {
        swatches.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { swatch ->
                    val active = selected == swatch.rgb
                    Column(
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .selectable(selected = active, role = Role.RadioButton) { onSelect(swatch.rgb) }
                            .semantics { contentDescription = swatch.name },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            Modifier.size(32.dp).clip(CircleShape)
                                .background(Color(0xFF000000.toInt() or swatch.rgb))
                                .border(if (active) 3.dp else 1.dp, if (active) Color.White else Hairline, CircleShape),
                        )
                        Text(swatch.name, color = if (active) WarmGold else TextSub, fontSize = 12.sp,
                            modifier = Modifier.padding(bottom = 8.dp))
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun BulbTile(
    light: OasisLight,
    modifier: Modifier = Modifier,
    roomPrefix: String? = null,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    val name = shortBulbName(light.name, roomPrefix)
    Row(
        modifier = modifier.clip(RoundedCornerShape(18.dp)).background(CardSurface)
            .border(1.dp, Hairline, RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen).padding(start = 12.dp, end = 5.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("$name ›", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PowerButton(name, light.power, onToggle)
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
