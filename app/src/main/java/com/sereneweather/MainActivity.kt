package com.sereneweather

import android.Manifest
import android.content.Intent
import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private data class Palette(val name: String, val background: Color, val surface: Color, val accent: Color, val text: Color, val muted: Color)

private val palettes = listOf(
    Palette("Midnight", Color(0xFF111B25), Color(0xFF1B2935), Color(0xFF8DC9B0), Color(0xFFE9F2EC), Color(0xFF9AABA8)),
    Palette("Sundown", Color(0xFF241B2A), Color(0xFF382638), Color(0xFFF2AF8D), Color(0xFFFFEEE6), Color(0xFFC4A9B4)),
    Palette("Meadow", Color(0xFF14231E), Color(0xFF20342B), Color(0xFFB4D48A), Color(0xFFF0F4E9), Color(0xFFA8B69C)),
    Palette("Ocean", Color(0xFF111E2B), Color(0xFF1A2D40), Color(0xFF89C8E8), Color(0xFFEAF4FB), Color(0xFF9FB4C3))
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SereinApp() }
    }
}

@Composable
private fun SereinApp() {
    val context = LocalContext.current
    var paletteIndex by rememberSaveable { mutableIntStateOf(0) }
    var selectedTab by rememberSaveable { mutableStateOf("Today") }
    var selectedSound by rememberSaveable { mutableStateOf("Forest") }
    var zenPlaying by remember { mutableStateOf(false) }
    var location by remember { mutableStateOf(DashboardRepository.selectedLocation(context)) }
    var prayerMethod by remember { mutableStateOf(DashboardRepository.selectedPrayerMethod(context)) }
    var prayerAlerts by remember { mutableStateOf(PrayerAlerts.isEnabled(context)) }
    var notificationPermissionGranted by remember { mutableStateOf(Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) }
    var notificationsEnabled by remember { mutableStateOf(PrayerAlerts.notificationsAvailable(context)) }
    var permissionNotice by remember { mutableStateOf<String?>(null) }
    var weatherSnapshot by remember { mutableStateOf(DashboardRepository.initialWeather()) }
    var prayersSnapshot by remember { mutableStateOf(DashboardRepository.initialPrayers()) }
    var weatherRefresh by remember { mutableIntStateOf(0) }
    var prayersRefresh by remember { mutableIntStateOf(0) }
    var activeWeatherKey by remember { mutableStateOf(location.id) }
    var activePrayersKey by remember { mutableStateOf("${location.id}_${prayerMethod.id}") }
    var now by remember { mutableStateOf(LocalTime.now(location.timeZone)) }
    var audioService by remember { mutableStateOf<AmbientAudioService?>(null) }
    val audioConnection = remember(context) {
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val connectedService = (service as? AmbientAudioService.LocalBinder)?.service() ?: return
                audioService = connectedService
                connectedService.setStateListener { playing, sound ->
                    zenPlaying = playing
                    selectedSound = sound
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                audioService = null
                zenPlaying = false
            }
        }
    }
    DisposableEffect(context, audioConnection) {
        val bound = context.bindService(Intent(context, AmbientAudioService::class.java), audioConnection, android.content.Context.BIND_AUTO_CREATE)
        onDispose {
            audioService?.setStateListener(null)
            if (bound) context.unbindService(audioConnection)
            audioService = null
        }
    }
    val lifecycleOwner = context as? LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                prayerAlerts = PrayerAlerts.isEnabled(context)
                notificationPermissionGranted = Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                notificationsEnabled = PrayerAlerts.notificationsAvailable(context)
                if (notificationsEnabled) permissionNotice = null
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationPermissionGranted = granted
        notificationsEnabled = PrayerAlerts.notificationsAvailable(context)
        if (granted && notificationsEnabled && prayersSnapshot.origin != DataOrigin.SAMPLE) {
            PrayerAlerts.enable(context, prayersSnapshot.value, location.timeZone)
            prayerAlerts = true
            permissionNotice = null
        } else if (!granted) {
            permissionNotice = "Notification permission is off; prayer reminders cannot appear."
        } else if (!notificationsEnabled) {
            permissionNotice = "Turn on Serein notifications in Android settings to receive reminders."
        }
    }
    val togglePrayerAlerts: () -> Unit = {
        if (prayerAlerts) {
            PrayerAlerts.disable(context)
            prayerAlerts = false
            permissionNotice = null
        } else if (prayersSnapshot.origin == DataOrigin.SAMPLE) {
            selectedTab = "Prayer"
        } else if (!notificationPermissionGranted) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!notificationsEnabled) {
            permissionNotice = "Turn on Serein notifications in Android settings to receive reminders."
        } else {
            PrayerAlerts.enable(context, prayersSnapshot.value, location.timeZone)
            prayerAlerts = true
            permissionNotice = null
        }
    }
    val p = palettes[paletteIndex]
    LaunchedEffect(location.id) {
        while (true) {
            now = LocalTime.now(location.timeZone)
            delay(1_000)
        }
    }
    LaunchedEffect(location.id, weatherRefresh) {
        while (true) {
            weatherSnapshot = if (activeWeatherKey == location.id) weatherSnapshot.copy(isLoading = true)
                else DashboardRepository.initialWeather(isLoading = true)
            activeWeatherKey = location.id
            weatherSnapshot = DashboardRepository.loadWeather(context, location)
            delay(30 * 60 * 1000L)
        }
    }
    LaunchedEffect(location.id, prayerMethod.id, prayersRefresh) {
        val key = "${location.id}_${prayerMethod.id}"
        while (true) {
            prayersSnapshot = if (activePrayersKey == key) prayersSnapshot.copy(isLoading = true)
                else DashboardRepository.initialPrayers(isLoading = true)
            activePrayersKey = key
            val fresh = DashboardRepository.loadPrayers(context, location, prayerMethod)
            prayersSnapshot = fresh
            if (PrayerAlerts.isEnabled(context) && fresh.origin != DataOrigin.SAMPLE) {
                PrayerAlerts.enable(context, fresh.value, location.timeZone)
            }
            delay(30 * 60 * 1000L)
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(background = p.background, surface = p.surface, primary = p.accent, onBackground = p.text, onSurface = p.text)) {
        Column(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(p.background, p.background.copy(red = (p.background.red + .025f).coerceAtMost(1f))))).padding(horizontal = 22.dp)
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("SEREIN", color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Text("A softer kind of day", color = p.muted, fontSize = 12.sp)
                }
                Text("☼  ${LocalDate.now(location.timeZone).format(DateTimeFormatter.ofPattern("EEE, d MMM"))}", color = p.text, fontSize = 13.sp)
            }

            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (selectedTab == "Today") {
                    TodayScreen(
                        p, now, weatherSnapshot.value, prayersSnapshot.value, location,
                        weatherSnapshot.status("weather", location.timeZone), prayersSnapshot.status("prayer times", location.timeZone),
                        zenPlaying, prayerAlerts, notificationsEnabled, selectedSound,
                        onZen = { selectedTab = "Zen" }, onTheme = { paletteIndex = (paletteIndex + 1) % palettes.size },
                        onSelectTheme = { paletteIndex = it }, onRetryWeather = { weatherRefresh++ }, onRetryPrayers = { prayersRefresh++ }
                    )
                } else if (selectedTab == "Zen") {
                    ZenScreen(p, zenPlaying, selectedSound, notificationsEnabled, onSelectSound = {
                        selectedSound = it
                        AmbientAudioService.command(context, AmbientAudioService.ACTION_SET_SOUND, it)
                    }) {
                        val action = if (zenPlaying) AmbientAudioService.ACTION_PAUSE else AmbientAudioService.ACTION_RESUME
                        AmbientAudioService.command(context, action, selectedSound)
                    }
                } else if (selectedTab == "Prayer") {
                    PrayerScreen(
                        p, prayersSnapshot.value, location, prayerMethod,
                        prayersSnapshot.status("prayer times", location.timeZone), prayerAlerts,
                        prayersSnapshot.origin != DataOrigin.SAMPLE, notificationsEnabled,
                        permissionNotice, togglePrayerAlerts
                    ) { prayersRefresh++ }
                } else {
                    SettingsScreen(
                        p, location, prayerMethod,
                        onLocationSelected = {
                            location = it
                            DashboardRepository.saveLocation(context, it)
                        },
                        onPrayerMethodSelected = {
                            prayerMethod = it
                            DashboardRepository.savePrayerMethod(context, it)
                        }
                    )
                }
            }

            NavigationBar(p, selectedTab) { selectedTab = it }
        }
    }
}

@Composable
private fun TodayScreen(
    p: Palette,
    now: LocalTime,
    weather: Weather,
    prayers: List<Prayer>,
    location: LocationOption,
    weatherStatus: String,
    prayerStatus: String,
    zenPlaying: Boolean,
    prayerAlerts: Boolean,
    notificationsEnabled: Boolean,
    selectedSound: String,
    onZen: () -> Unit,
    onTheme: () -> Unit,
    onSelectTheme: (Int) -> Unit,
    onRetryWeather: () -> Unit,
    onRetryPrayers: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("Good day,", color = p.muted, fontSize = 17.sp)
                Text("take a breath.", color = p.text, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(now.format(DateTimeFormatter.ofPattern("HH:mm:ss")), color = p.accent, fontSize = 24.sp, fontWeight = FontWeight.Light)
                Text("LOCATION LOCAL TIME", color = p.muted, fontSize = 9.sp, letterSpacing = 1.4.sp)
            }
        }

        Spacer(Modifier.height(20.dp))
        Surface(color = p.surface, shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("WEATHER  ·  ${location.name.uppercase()}", color = p.muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(7.dp))
                    Text("${weather.temperature}°", color = p.text, fontSize = 42.sp, fontWeight = FontWeight.Light)
                    Text(weather.condition, color = p.text, fontSize = 14.sp)
                    Text("Feels like ${weather.feelsLike}°  ·  H ${weather.high}°  L ${weather.low}°", color = p.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
                    Text(weatherStatus, color = p.muted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp).clickable(onClickLabel = "Retry weather data", role = Role.Button) { onRetryWeather() })
                }
                Text("☁️", fontSize = 54.sp, modifier = Modifier.padding(end = 8.dp))
            }
        }

        Spacer(Modifier.height(15.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val nextPrayer = prayers.filter { prayer -> runCatching { LocalTime.parse(prayer.time, DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.US)).isAfter(now) }.getOrDefault(false) }.firstOrNull() ?: prayers.first()
            QuickCard(p, "NEXT PRAYER", nextPrayer.name, nextPrayer.time, "◷", Modifier.weight(1f))
            QuickCard(
                p, "AZAN ALERTS",
                when { prayerAlerts && !notificationsEnabled -> "Check"; prayerAlerts -> "On"; else -> "Off" },
                when { prayerAlerts && !notificationsEnabled -> "Notifications off"; prayerAlerts -> "5 daily reminders"; else -> "Reminders paused" },
                "◉", Modifier.weight(1f)
            )
        }
        Text(prayerStatus, color = p.muted, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp).clickable(onClickLabel = "Retry prayer times", role = Role.Button) { onRetryPrayers() })

        Spacer(Modifier.height(17.dp))
        Surface(color = p.surface, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().clickable { onZen() }) {
            Row(Modifier.padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(45.dp).clip(CircleShape).background(p.accent.copy(alpha = .14f)), contentAlignment = Alignment.Center) { Text("♫", color = p.accent, fontSize = 22.sp) }
                Column(Modifier.weight(1f).padding(start = 13.dp)) {
                    Text("Zen mode", color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(if (zenPlaying) "Now playing · Quiet $selectedSound" else "A little space to unwind", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
                }
                Text(if (zenPlaying) "Ⅱ" else "▶", color = p.accent, fontSize = 18.sp, modifier = Modifier.clickable { onZen() }.padding(8.dp))
            }
        }

        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Set the mood", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text("More themes  ›", color = p.accent, fontSize = 12.sp, modifier = Modifier.clickable { onTheme() })
        }
        Spacer(Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            items(palettes.size) { i ->
                val theme = palettes[i]
                Row(Modifier.clip(RoundedCornerShape(50)).background(if (theme.name == p.name) p.accent.copy(alpha = .18f) else p.surface).clickable { onSelectTheme(i) }.padding(horizontal = 13.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(theme.accent))
                    Text("  ${theme.name}", color = if (theme.name == p.name) p.accent else p.muted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun QuickCard(p: Palette, label: String, title: String, detail: String, icon: String, modifier: Modifier) {
    Surface(color = p.surface, shape = RoundedCornerShape(22.dp), modifier = modifier) {
        Column(Modifier.padding(15.dp)) {
            Text("$icon  $label", color = p.muted, fontSize = 9.sp, letterSpacing = .8.sp)
            Text(title, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, modifier = Modifier.padding(top = 12.dp))
            Text(detail, color = p.accent, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

@Composable
private fun ZenScreen(p: Palette, playing: Boolean, selectedSound: String, notificationsEnabled: Boolean, onSelectSound: (String) -> Unit, toggle: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("YOUR QUIET PLACE", color = p.muted, fontSize = 10.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(35.dp))
        Box(Modifier.size(210.dp).clip(CircleShape).background(Brush.radialGradient(listOf(p.accent.copy(alpha = .25f), p.surface))), contentAlignment = Alignment.Center) {
            Box(Modifier.size(150.dp).clip(CircleShape).background(p.accent.copy(alpha = .08f)), contentAlignment = Alignment.Center) { Text("〰", color = p.accent, fontSize = 64.sp) }
        }
        Text("Quiet ${selectedSound.lowercase()}", color = p.text, fontSize = 28.sp, fontWeight = FontWeight.Light, modifier = Modifier.padding(top = 28.dp))
        Text("Ambient sounds for a slower moment", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(28.dp))
        Button(onClick = toggle, colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.background), shape = RoundedCornerShape(50)) {
            Text(if (playing) "Ⅱ   Pause session" else "▶   Start session", modifier = Modifier.padding(horizontal = 15.dp, vertical = 5.dp), fontWeight = FontWeight.SemiBold)
        }
        Text(
            when {
                playing && !notificationsEnabled -> "Android notifications are off; system playback controls may be unavailable."
                playing -> "Session running · continuous play"
                else -> "Choose a sound and settle in"
            },
            color = p.muted,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(top = 12.dp)
        )
        Spacer(Modifier.height(36.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Forest", "Rain", "Ocean").forEachIndexed { i, name ->
                Surface(color = if (name == selectedSound) p.accent.copy(alpha = .18f) else p.surface, shape = RoundedCornerShape(18.dp), modifier = Modifier.clickable { onSelectSound(name) }) {
                    Text("${listOf("♧", "☂", "≈")[i]}  $name", color = if (name == selectedSound) p.accent else p.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
                }
            }
        }
    }
}

@Composable
private fun PrayerScreen(
    p: Palette,
    prayers: List<Prayer>,
    location: LocationOption,
    prayerMethod: PrayerMethod,
    dataStatus: String,
    alerts: Boolean,
    canEnableAlerts: Boolean,
    notificationsEnabled: Boolean,
    permissionNotice: String?,
    onToggle: () -> Unit,
    onRetry: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(top = 32.dp)) {
        Text("Prayer times", color = p.text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        Text("${location.name}  ·  ${LocalDate.now(location.timeZone).format(DateTimeFormatter.ofPattern("EEE, d MMM"))}", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp, bottom = 20.dp))
        prayers.forEachIndexed { index, prayer ->
            Surface(color = if (index == 2) p.accent.copy(alpha = .12f) else p.surface, shape = RoundedCornerShape(17.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 9.dp)) {
                Row(Modifier.padding(horizontal = 17.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(prayer.name, color = if (index == 2) p.accent else p.text, fontSize = 15.sp, fontWeight = if (index == 2) FontWeight.SemiBold else FontWeight.Normal)
                    Text(prayer.time, color = if (index == 2) p.accent else p.muted, fontSize = 14.sp)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Surface(color = p.surface, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth().clickable(enabled = alerts || canEnableAlerts) { onToggle() }) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Azan reminders", color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        when {
                            alerts -> "Prayer alerts are enabled"
                            canEnableAlerts -> "Prayer alerts are paused"
                            else -> "Available after prayer times load"
                        },
                        color = p.muted,
                        fontSize = 12.sp
                    )
                }
                Switch(checked = alerts, onCheckedChange = { onToggle() }, enabled = alerts || canEnableAlerts)
            }
        }
        if (!notificationsEnabled) {
            Text("Android notifications are off; enabled reminders may not be delivered.", color = p.muted, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 8.dp))
        }
        permissionNotice?.let { Text(it, color = p.muted, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 6.dp)) }
        Text("$dataStatus · Prayer method: ${prayerMethod.name}. Tap to retry.", color = p.muted, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 12.dp).clickable(onClickLabel = "Retry prayer times", role = Role.Button) { onRetry() })
    }
}

@Composable
private fun SettingsScreen(
    p: Palette,
    location: LocationOption,
    prayerMethod: PrayerMethod,
    onLocationSelected: (LocationOption) -> Unit,
    onPrayerMethodSelected: (PrayerMethod) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(top = 32.dp)) {
        Text("Settings", color = p.text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        Text("Choose the place and calculation used for daily information.", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, bottom = 24.dp))
        Text("LOCATION", color = p.muted, fontSize = 10.sp, letterSpacing = 1.4.sp)
        SettingsSelector(location.name, DashboardRepository.locations, { it.name }, onLocationSelected)
        Text("Weather and prayer requests use this city's coordinates and time zone. No device location permission is needed.", color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
        Text("PRAYER CALCULATION", color = p.muted, fontSize = 10.sp, letterSpacing = 1.4.sp)
        SettingsSelector(prayerMethod.name, DashboardRepository.prayerMethods, { it.name }, onPrayerMethodSelected)
        Text("Calculation conventions vary. Confirm the selected method with your local community before relying on reminders.", color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun <T> SettingsSelector(selectedName: String, options: List<T>, name: (T) -> String, onSelected: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(selectedName, modifier = Modifier.weight(1f))
            Text("⌄")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(name(option)) },
                    onClick = {
                        onSelected(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun NavigationBar(p: Palette, selectedTab: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp, top = 12.dp).clip(RoundedCornerShape(22.dp)).background(p.surface).padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        listOf("Today" to "⌂", "Zen" to "♫", "Prayer" to "◷", "Settings" to "⚙").forEach { (name, icon) ->
            Column(
                Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Tab) { onSelect(name) }
                    .semantics(mergeDescendants = true) {
                        contentDescription = name
                        selected = selectedTab == name
                        role = Role.Tab
                    }
                    .padding(horizontal = 18.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(icon, color = if (selected == name) p.accent else p.muted, fontSize = 19.sp)
                Text(name, color = if (selected == name) p.accent else p.muted, fontSize = 10.sp)
            }
        }
    }
}
