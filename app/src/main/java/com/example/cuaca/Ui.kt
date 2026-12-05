@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.cuaca

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate
import java.time.format.TextStyle as DateStyle
import java.util.Locale
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class Units(private val f: Boolean) {
    fun t(c: Double) = "${(if (f) c * 9 / 5 + 32 else c).roundToInt()}°"
}

private val idLocale: Locale = Locale.forLanguageTag("id")
private fun hourLabel(h: Hour) = "%02d.00".format(h.time.hour)

@Composable
fun CuacaApp(vm: WeatherViewModel = viewModel()) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val snack = remember { SnackbarHostState() }
    var showSearch by remember { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.any { it }) vm.useGps()
    }
    fun gps() {
        val ok = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (ok) vm.useGps()
        else permLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
    }
    LaunchedEffect(Unit) { if (vm.firstRun) gps() }

    val scope = rememberCoroutineScope()
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.switchRainAlert(true)
        else scope.launch { snack.showSnackbar("Izin notifikasi ditolak. Aktifkan lewat pengaturan aplikasi.") }
    }
    fun toggleRain(on: Boolean) {
        if (!on) vm.switchRainAlert(false)
        else if (Notifier.canPost(ctx)) vm.switchRainAlert(true)
        else notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(vm.error) { vm.error?.let { snack.showSnackbar(it) } }

    val unit = Units(vm.fahrenheit)
    val isFav = vm.favorites.any { it.lat == vm.place.lat && it.lon == vm.place.lon }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            LargeTopAppBar(
                title = { Text(vm.place.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    IconButton(onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.toggleFavorite()
                    }) {
                        Icon(if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorit")
                    }
                    IconButton(onClick = { vm.weather?.let { shareWeather(ctx, vm.place, it, unit) } }) {
                        Icon(Icons.Default.Share, "Bagikan")
                    }
                    IconButton(onClick = { gps() }) { Icon(Icons.Default.LocationOn, "Lokasi saya") }
                    IconButton(onClick = { showSearch = true }) { Icon(Icons.Default.Search, "Cari kota") }
                },
                scrollBehavior = scroll
            )
        }
    ) { pad ->
        PullToRefreshBox(
            isRefreshing = vm.loading,
            onRefresh = vm::refresh,
            modifier = Modifier.padding(pad).fillMaxSize()
        ) {
            val w = vm.weather
            if (w == null) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    Arrangement.Center,
                    Alignment.CenterHorizontally
                ) {
                    if (!vm.loading) {
                        Text("Data belum termuat")
                        Spacer(Modifier.height(12.dp))
                        FilledTonalButton(onClick = vm::refresh) { Text("Coba lagi") }
                    }
                }
            } else {
                val lo = w.days.minOf { it.min }
                val hi = w.days.maxOf { it.max }
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { Hero(w, unit) }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(vm.favorites) { p ->
                                    FilterChip(
                                        selected = p.lat == vm.place.lat && p.lon == vm.place.lon,
                                        onClick = { vm.select(p) },
                                        label = { Text(p.name) }
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            SingleChoiceSegmentedButtonRow {
                                listOf("°C", "°F").forEachIndexed { i, t ->
                                    SegmentedButton(
                                        selected = (i == 1) == vm.fahrenheit,
                                        onClick = { vm.setUnit(i == 1) },
                                        shape = SegmentedButtonDefaults.itemShape(i, 2)
                                    ) { Text(t) }
                                }
                            }
                        }
                    }
                    if (w.days.first().uv >= 6.0) item { UvBanner(w.days.first().uv.roundToInt()) }
                    item { HourlyCard(w.hours, unit) }
                    item { Details(w, vm.windMs) { vm.toggleWind() } }
                    w.aqi?.let { a -> item { AqiCard(a, w.pm25, w.pm10) } }
                    item {
                        RainAlertCard(vm.rainAlert, { toggleRain(it) }) {
                            Notifier.show(ctx, "Tes notifikasi 🔔", "Kalau kamu melihat ini, peringatan hujan siap bekerja.")
                        }
                    }
                    item {
                        Card(
                            Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.extraLarge,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            Column(Modifier.padding(8.dp)) {
                                Text(
                                    "7 hari ke depan",
                                    Modifier.padding(12.dp, 8.dp),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                w.days.forEach { DayRow(it, unit, lo, hi, w.now.toLocalDate()) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSearch) SearchSheet(vm) { showSearch = false }
}

@Composable
fun Hero(w: Weather, unit: Units) {
    val (icon, label) = wmo(w.code, w.isDay)
    val today = w.days.first()
    val bob by rememberInfiniteTransition(label = "bob").animateFloat(
        initialValue = -6f,
        targetValue = 6f,
        animationSpec = infiniteRepeatable(tween(2500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bobY"
    )
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = ink
        )
    ) {
        Box {
            Backdrop(w.code, w.isDay, ink, MaterialTheme.colorScheme.tertiary, Modifier.matchParentSize())
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(icon, fontSize = 88.sp, modifier = Modifier.offset(y = bob.dp))
                Text(unit.t(w.temp), style = MaterialTheme.typography.displayLarge)
                Text(label, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Terasa ${unit.t(w.feels)} · ↑ ${unit.t(today.max)}  ↓ ${unit.t(today.min)}",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

/** Latar animasi di kartu utama: hujan, salju, bintang, matahari, awan, atau petir sesuai cuaca. */
@Composable
fun Backdrop(code: Int, day: Boolean, ink: Color, glow: Color, modifier: Modifier = Modifier) {
    val t by rememberInfiniteTransition(label = "fx").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing)),
        label = "fxT"
    )
    val seeds = remember {
        val r = java.util.Random(7)
        List(70) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat()) }
    }
    val kind = when (code) {
        in 51..67, in 80..82 -> 1
        in 71..77, 85, 86 -> 2
        95, 96, 99 -> 3
        0, 1 -> if (day) 4 else 5
        else -> 6
    }
    val twoPi = 2f * PI.toFloat()
    Canvas(modifier) {
        val u = 1.dp.toPx()
        val w = size.width
        val h = size.height
        if (kind == 1 || kind == 3) {
            val n = if (kind == 3) 70 else 45
            for (i in 0 until n) {
                val (sx, sy, sv) = seeds[i]
                val speed = 1 + (sv * 3).toInt()
                val x = sx * w
                val y = ((sy + t * speed) % 1f) * h
                drawLine(ink.copy(alpha = 0.35f), Offset(x, y), Offset(x - 5 * u, y + 16 * u), strokeWidth = 1.5f * u)
            }
            if (kind == 3 && t > 0.50f && t < 0.53f) drawRect(Color.White.copy(alpha = 0.18f))
        } else if (kind == 2) {
            for (i in 0 until 40) {
                val (sx, sy, sv) = seeds[i]
                val speed = 1 + (sv * 2).toInt()
                val x = (sx + 0.03f * sin(twoPi * (t * speed + sv))) * w
                val y = ((sy + t * speed) % 1f) * h
                drawCircle(ink.copy(alpha = 0.45f), (1.5f + 2.5f * sv) * u, Offset(x, y))
            }
        } else if (kind == 4) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(glow.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(w * 0.85f, h * 0.1f),
                    radius = (150f + 15f * sin(twoPi * t)) * u
                ),
                radius = (150f + 15f * sin(twoPi * t)) * u,
                center = Offset(w * 0.85f, h * 0.1f)
            )
        } else if (kind == 5) {
            for (i in 0 until 40) {
                val (sx, sy, sv) = seeds[i]
                val a = 0.2f + 0.7f * abs(sin(PI.toFloat() * (t * (1 + (sv * 3).toInt()) + sy)))
                drawCircle(ink.copy(alpha = a), (1f + 1.5f * sv) * u, Offset(sx * w, sy * h * 0.7f))
            }
        } else {
            for (i in 0 until 5) {
                val (sx, sy, sv) = seeds[i]
                val r = (40f + 30f * sv) * u
                val x = ((sx + t) % 1f) * (w + 2 * r) - r
                val y = (0.1f + 0.7f * sy) * h
                drawCircle(ink.copy(alpha = 0.08f), r, Offset(x, y))
                drawCircle(ink.copy(alpha = 0.08f), r * 0.7f, Offset(x + r * 0.8f, y + r * 0.2f))
            }
        }
    }
}

@Composable
fun AqiCard(aqi: Int, pm25: Double?, pm10: Double?) {
    var open by remember { mutableStateOf(false) }
    val (label, advice) = when {
        aqi <= 50 -> "Baik" to "Udara bersih, aman untuk beraktivitas di luar."
        aqi <= 100 -> "Sedang" to "Cukup baik. Orang yang sangat sensitif sebaiknya tidak terlalu lama di luar."
        aqi <= 150 -> "Tidak sehat bagi kelompok sensitif" to "Anak-anak, lansia, dan penderita asma sebaiknya mengurangi aktivitas di luar."
        aqi <= 200 -> "Tidak sehat" to "Kurangi aktivitas berat di luar ruangan dan pertimbangkan memakai masker."
        aqi <= 300 -> "Sangat tidak sehat" to "Hindari aktivitas di luar ruangan; pakai masker bila harus keluar."
        else -> "Berbahaya" to "Tetap di dalam ruangan dan tutup jendela."
    }
    val marker = MaterialTheme.colorScheme.onSurface
    Card(
        onClick = { open = !open },
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(Modifier.padding(20.dp).animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🍃", fontSize = 28.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Kualitas udara (AQI)", style = MaterialTheme.typography.bodySmall)
                    Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Text("$aqi", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                val u = 1.dp.toPx()
                val bar = 8 * u
                drawRoundRect(
                    Brush.horizontalGradient(
                        listOf(Color(0xFF4CAF50), Color(0xFFFFEB3B), Color(0xFFFF9800), Color(0xFFF44336), Color(0xFF9C27B0))
                    ),
                    topLeft = Offset(0f, (size.height - bar) / 2),
                    size = Size(size.width, bar),
                    cornerRadius = CornerRadius(bar / 2)
                )
                val x = size.width * (aqi / 300f).coerceIn(0f, 1f)
                drawCircle(marker, 8 * u, Offset(x, size.height / 2))
                drawCircle(Color.White, 3 * u, Offset(x, size.height / 2))
            }
            if (open) {
                Text(advice, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium)
                Text(
                    "PM2.5: ${pm25?.roundToInt() ?: "-"} µg/m³ · PM10: ${pm10?.roundToInt() ?: "-"} µg/m³",
                    Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun HourlyCard(hours: List<Hour>, unit: Units) {
    var sel by remember(hours) { mutableIntStateOf(0) }
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    LaunchedEffect(sel) { listState.animateScrollToItem((sel - 1).coerceAtLeast(0)) }
    val pick = { f: Float ->
        val n = (f * (hours.size - 1)).roundToInt().coerceIn(0, hours.size - 1)
        if (n != sel) {
            sel = n
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    val line = MaterialTheme.colorScheme.primary
    val guide = MaterialTheme.colorScheme.outlineVariant
    val bg = MaterialTheme.colorScheme.surfaceContainerHigh
    val h = hours[sel]

    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = bg)
    ) {
        Column(Modifier.padding(vertical = 16.dp)) {
            Text(
                "${if (sel == 0) "Sekarang" else hourLabel(h)} · ${unit.t(h.temp)} · ${wmo(h.code, true).second} · 💧${h.rain}%",
                Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "Geser grafik atau pilih jam untuk melihat detail",
                Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Canvas(
                Modifier.fillMaxWidth().height(120.dp).padding(horizontal = 20.dp, vertical = 8.dp)
                    .pointerInput(hours) { detectTapGestures { pick(it.x / size.width) } }
                    .pointerInput(hours) { detectHorizontalDragGestures { c, _ -> pick(c.position.x / size.width) } }
            ) {
                val lo = hours.minOf { it.temp }
                val hi = hours.maxOf { it.temp }
                val r = (hi - lo).coerceAtLeast(1.0)
                val pts = hours.mapIndexed { i, x ->
                    Offset(
                        i * size.width / (hours.size - 1),
                        size.height * (0.1f + 0.8f * (1 - ((x.temp - lo) / r).toFloat()))
                    )
                }
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    for (i in 1 until pts.size) {
                        val a = pts[i - 1]
                        val b = pts[i]
                        val mx = (a.x + b.x) / 2
                        cubicTo(mx, a.y, mx, b.y, b.x, b.y)
                    }
                }
                drawPath(path, line, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
                val s = pts[sel]
                drawLine(guide, Offset(s.x, 0f), Offset(s.x, size.height), 2.dp.toPx())
                drawCircle(line, 9.dp.toPx(), s)
                drawCircle(bg, 4.dp.toPx(), s)
            }
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(hours) { i, x ->
                    val on = i == sel
                    Surface(
                        onClick = { sel = i },
                        shape = MaterialTheme.shapes.large,
                        color = if (on) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHighest
                    ) {
                        Column(
                            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(if (i == 0) "Kini" else hourLabel(x), style = MaterialTheme.typography.labelMedium)
                            Text(wmo(x.code, x.time.hour in 6..18).first, fontSize = 24.sp)
                            Text(unit.t(x.temp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

fun uvLabel(uv: Int) = when {
    uv <= 2 -> "Rendah"
    uv <= 5 -> "Sedang"
    uv <= 7 -> "Tinggi"
    uv <= 10 -> "Sangat tinggi"
    else -> "Ekstrem"
}

@Composable
fun UvBanner(uv: Int) {
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
        )
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("☀️", fontSize = 28.sp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    "UV ${uvLabel(uv).lowercase()} hari ini ($uv)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Pakai tabir surya dan hindari matahari terik sekitar pukul 10.00–15.00.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
fun Details(w: Weather, windMs: Boolean, onWind: () -> Unit) {
    val d = w.days.first()
    val uv = d.uv.roundToInt()
    val wind = if (windMs) "%.1f m/s".format(w.wind / 3.6) else "${w.wind.roundToInt()} km/j"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("💧", "Kelembapan", "${w.humidity}%", Modifier.weight(1f))
            Tile("💨", "Angin ⇄", wind, Modifier.weight(1f), onWind)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("🧭", "Tekanan", "${w.pressure.roundToInt()} hPa", Modifier.weight(1f))
            Tile("🕶️", "Indeks UV", "$uv · ${uvLabel(uv)}", Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("🌅", "Terbit", d.sunrise, Modifier.weight(1f))
            Tile("🌇", "Terbenam", d.sunset, Modifier.weight(1f))
        }
    }
}

@Composable
fun Tile(emoji: String, title: String, value: String, modifier: Modifier, onClick: (() -> Unit)? = null) {
    val body: @Composable ColumnScope.() -> Unit = {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, fontSize = 28.sp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.bodySmall)
                Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    if (onClick != null) {
        Card(onClick = onClick, modifier = modifier, shape = MaterialTheme.shapes.large, colors = colors, content = body)
    } else {
        Card(modifier = modifier, shape = MaterialTheme.shapes.large, colors = colors, content = body)
    }
}

fun shareWeather(ctx: Context, p: Place, w: Weather, u: Units) {
    val d = w.days.first()
    val text = "Cuaca di ${p.name}: ${u.t(w.temp)}, ${wmo(w.code, w.isDay).second}. " +
        "↑ ${u.t(d.max)} ↓ ${u.t(d.min)}, peluang hujan ${d.rain}% hari ini."
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(send, "Bagikan cuaca").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
fun DayRow(d: Day, unit: Units, lo: Double, hi: Double, today: LocalDate) {
    var open by remember { mutableStateOf(false) }
    val track = MaterialTheme.colorScheme.surfaceVariant
    val bar = MaterialTheme.colorScheme.tertiary
    val (icon, label) = wmo(d.code, true)
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .clickable { open = !open }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .animateContentSize()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (d.date == today) "Hari ini" else d.date.dayOfWeek.getDisplayName(DateStyle.SHORT, idLocale),
                Modifier.width(72.dp),
                fontWeight = FontWeight.Medium
            )
            Text(icon, fontSize = 24.sp)
            Text("💧${d.rain}%", Modifier.padding(start = 8.dp).width(56.dp), style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.weight(1f))
            Text(unit.t(d.min), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Canvas(Modifier.width(72.dp).height(6.dp)) {
                val a = ((d.min - lo) / (hi - lo).coerceAtLeast(1.0)).toFloat()
                val b = ((d.max - lo) / (hi - lo).coerceAtLeast(1.0)).toFloat()
                val cr = CornerRadius(size.height / 2)
                drawRoundRect(track, cornerRadius = cr)
                drawRoundRect(
                    bar,
                    topLeft = Offset(size.width * a, 0f),
                    size = Size(size.width * (b - a).coerceAtLeast(0.1f), size.height),
                    cornerRadius = cr
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(unit.t(d.max), fontWeight = FontWeight.Bold)
        }
        if (open) {
            Text(
                "$label · Terbit ${d.sunrise} · Terbenam ${d.sunset} · UV ${d.uv.roundToInt()}",
                Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun SearchSheet(vm: WeatherViewModel, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { vm.search("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
            OutlinedTextField(
                value = q,
                onValueChange = { q = it; vm.search(it) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Cari kota") },
                singleLine = true,
                shape = CircleShape,
                leadingIcon = { Icon(Icons.Default.Search, null) }
            )
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(vm.results) { p ->
                    ListItem(
                        headlineContent = { Text(p.name) },
                        supportingContent = { Text(p.sub) },
                        modifier = Modifier.clickable { vm.select(p); onDismiss() },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                    )
                }
            }
        }
    }
}

@Composable
fun RainAlertCard(on: Boolean, onToggle: (Boolean) -> Unit, onTest: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🔔", fontSize = 28.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Peringatan hujan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Kabari saya jika akan hujan dalam 3 jam ke depan", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = on, onCheckedChange = onToggle)
            }
            if (on) TextButton(onClick = onTest) { Text("Kirim notifikasi tes") }
        }
    }
}
