package pm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pm.data.Repository
import planner.DEFAULT_DURATION_MIN
import planner.EligibleItem
import planner.EntryStatus
import planner.Node
import planner.TimelineEntry
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DayStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

// Day view: 1 dp per minute, so an hour is 60 dp and the 24-hour window is 1440 dp tall.
private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
private val NOTIFY_OPTIONS = listOf<Pair<Int?, String>>(null to "None", 0 to "At start", -10 to "10 min before", -30 to "30 min before")
private val WEEK_ORDER = listOf(
    DayOfWeek.SATURDAY, DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY,
    DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
)

private class Confirm(val message: String, val action: suspend () -> Unit)

@Composable
fun TimelineTab(repo: Repository, nodes: List<Node>) {
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val winStart = remember { Instant.now().atZone(zone).truncatedTo(ChronoUnit.HOURS).toInstant() }
    val winEnd = remember(winStart) { winStart.plus(Duration.ofHours(24)) }
    val flow = remember(winStart) { repo.observeWindow(winStart, winEnd) }
    val entries by flow.collectAsState(initial = emptyList())
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = Instant.now() } }

    var placeAt by remember { mutableStateOf<Instant?>(null) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var showRoutine by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    val titles = remember(nodes) { nodes.associate { it.id to it.title } }
    val selected = entries.firstOrNull { it.id == selectedId }

    fun names(hits: List<TimelineEntry>) = hits.joinToString { titles[it.nodeId] ?: "?" }

    fun tryPlace(node: Node, at: Instant) {
        val end = at.plus(Duration.ofMinutes((node.estimateMin ?: DEFAULT_DURATION_MIN).toLong()))
        scope.launch {
            val hits = repo.overlapsFor(at, end)
            val go: suspend () -> Unit = { repo.place(node.id, at) }
            if (hits.isEmpty()) go() else confirm = Confirm("This overlaps: ${names(hits)}. Place it here anyway?", go)
        }
    }

    fun tryMove(e: TimelineEntry, deltaMin: Int) {
        val ns = e.startAt.plus(Duration.ofMinutes(deltaMin.toLong()))
        val ne = e.endAt.plus(Duration.ofMinutes(deltaMin.toLong()))
        scope.launch {
            val hits = repo.overlapsFor(ns, ne).filter { it.id != e.id }
            val go: suspend () -> Unit = { repo.moveEntry(e.id, ns) }
            if (hits.isEmpty()) go() else confirm = Confirm("Moving it here overlaps: ${names(hits)}. Move anyway?", go)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(winStart.atZone(zone).format(DateTimeFormatter.ofPattern("EEE d MMM")) + " · next 24h", Modifier.weight(1f))
            TextButton(onClick = { showRoutine = true }) { Text("+ Routine") }
        }
        Row(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Column(Modifier.width(52.dp)) {
                for (h in 0 until 24) {
                    Box(Modifier.height(60.dp).fillMaxWidth()) {
                        Text(winStart.plus(Duration.ofHours(h.toLong())).atZone(zone).format(TIME_FMT),
                            Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Box(
                Modifier.weight(1f).height(1440.dp).padding(end = 8.dp).pointerInput(winStart) {
                    detectTapGestures { off ->
                        val minutes = ((off.y / density) / 15f).toInt() * 15
                        placeAt = winStart.plus(Duration.ofMinutes(minutes.toLong()))
                    }
                }
            ) {
                for (h in 0 until 24) {
                    Box(Modifier.fillMaxWidth().offset(y = (h * 60).dp).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                }
                val visible = entries.filter { it.status != EntryStatus.SKIPPED }
                val (routineEntries, oneOffs) = visible.partition { it.routineId != null }
                (routineEntries + oneOffs).forEach { e ->
                    key(e.id) {
                        EntryBox(e, titles[e.nodeId] ?: "", winStart, zone,
                            onClick = { selectedId = e.id }, onMove = { delta -> tryMove(e, delta) })
                    }
                }
                val nowMin = Duration.between(winStart, now).toMinutes().toInt()
                if (nowMin in 0..1440) {
                    Box(Modifier.fillMaxWidth().offset(y = nowMin.dp).height(2.dp).background(MaterialTheme.colorScheme.error))
                }
            }
        }
    }

    placeAt?.let { at ->
        PlaceDialog(repo, at, zone, onDismiss = { placeAt = null }, onChoose = { n -> placeAt = null; tryPlace(n, at) })
    }
    selected?.let { e -> EntryDialog(e, titles[e.nodeId] ?: "", zone, repo, scope, onDismiss = { selectedId = null }) }
    if (showRoutine) RoutineDialog(repo, scope, onDismiss = { showRoutine = false })
    confirm?.let { c ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Overlap") },
            text = { Text(c.message) },
            confirmButton = { TextButton({ scope.launch { c.action() }; confirm = null }) { Text("Yes") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EntryBox(e: TimelineEntry, title: String, winStart: Instant, zone: ZoneId, onClick: () -> Unit, onMove: (Int) -> Unit) {
    val dens = LocalDensity.current.density
    val isRoutine = e.routineId != null
    val topMin = Duration.between(winStart, e.startAt).toMinutes().coerceAtLeast(0).toInt()
    val botMin = Duration.between(winStart, e.endAt).toMinutes().coerceAtMost(1440).toInt()
    val heightDp = (botMin - topMin).coerceAtLeast(22)
    var dragY by remember(e.id, e.startAt) { mutableFloatStateOf(0f) }
    val done = e.status == EntryStatus.DONE
    val color = if (isRoutine) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.primaryContainer
    Box(
        Modifier.fillMaxWidth()
            .padding(start = if (isRoutine) 0.dp else 28.dp)
            .offset { IntOffset(0, (topMin * dens + dragY).roundToInt()) }
            .height(heightDp.dp)
            .alpha(if (done) 0.55f else 1f)
            .background(color, RoundedCornerShape(6.dp))
            .pointerInput(e.id, e.startAt) {
                detectDragGesturesAfterLongPress(
                    onDrag = { change, amount -> change.consume(); dragY += amount.y },
                    onDragEnd = {
                        val delta = ((dragY / dens) / 15f).roundToInt() * 15
                        dragY = 0f
                        if (delta != 0) onMove(delta)
                    },
                    onDragCancel = { dragY = 0f },
                )
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            title + "  " + e.startAt.atZone(zone).format(TIME_FMT),
            style = MaterialTheme.typography.labelMedium,
            textDecoration = if (done) TextDecoration.LineThrough else null,
        )
    }
}

@Composable
private fun PlaceDialog(repo: Repository, at: Instant, zone: ZoneId, onDismiss: () -> Unit, onChoose: (Node) -> Unit) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    val choices by produceState(emptyList<EligibleItem>()) { value = repo.eligible() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Place at " + at.atZone(zone).format(TIME_FMT)) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(title, { title = it }, Modifier.weight(1f), singleLine = true, label = { Text("New task") })
                    TextButton({
                        val t = title.trim()
                        if (t.isNotEmpty()) scope.launch { onChoose(repo.addTask(t)) }
                    }) { Text("Add") }
                }
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(choices, key = { it.node.id }) { choice ->
                        TextButton({ onChoose(choice.node) }, Modifier.fillMaxWidth()) { Text(choice.node.title) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun EntryDialog(e: TimelineEntry, title: String, zone: ZoneId, repo: Repository, scope: CoroutineScope, onDismiss: () -> Unit) {
    val isRoutine = e.routineId != null
    val done = e.status == EntryStatus.DONE
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(e.startAt.atZone(zone).format(TIME_FMT) + " – " + e.endAt.atZone(zone).format(TIME_FMT))
                Spacer(Modifier.height(8.dp))
                Text("Notify", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    NOTIFY_OPTIONS.forEach { (value, label) ->
                        FilterChip(
                            selected = e.notify == value,
                            onClick = { scope.launch { repo.setEntryNotify(e.id, value) } },
                            label = { Text(label) },
                            modifier = Modifier.padding(end = 6.dp),
                        )
                    }
                }
                Row {
                    TextButton({
                        scope.launch { repo.setEntryStatus(e.id, if (done) EntryStatus.PLANNED else EntryStatus.DONE) }
                        onDismiss()
                    }) { Text(if (done) "Undo done" else "Mark done") }
                    TextButton({
                        scope.launch { if (isRoutine) repo.setEntryStatus(e.id, EntryStatus.SKIPPED) else repo.deleteEntry(e.id) }
                        onDismiss()
                    }) { Text(if (isRoutine) "Skip this time" else "Remove") }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Close") } },
    )
}

/** Temporary routine form; the weekly grid editor (step 6) replaces it. */
@Composable
private fun RoutineDialog(repo: Repository, scope: CoroutineScope, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var from by remember { mutableStateOf("07:00") }
    var to by remember { mutableStateOf("14:00") }
    val days = remember { mutableStateListOf<DayOfWeek>() }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New routine") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name (Work, Sleep, Gym…)") })
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                    WEEK_ORDER.forEach { d ->
                        FilterChip(
                            selected = d in days,
                            onClick = { if (d in days) days.remove(d) else days.add(d) },
                            label = { Text(d.getDisplayName(DayStyle.SHORT, Locale.ENGLISH)) },
                            modifier = Modifier.padding(end = 6.dp),
                        )
                    }
                }
                Row {
                    OutlinedTextField(from, { from = it }, Modifier.weight(1f), singleLine = true, label = { Text("From (HH:mm)") })
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(to, { to = it }, Modifier.weight(1f), singleLine = true, label = { Text("To") })
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton({
                val f = runCatching { LocalTime.parse(from.trim()) }.getOrNull()
                val t = runCatching { LocalTime.parse(to.trim()) }.getOrNull()
                val problem = when {
                    name.isBlank() -> "Name is required"
                    days.isEmpty() -> "Pick at least one day"
                    f == null || t == null -> "Times must look like 07:00"
                    f == t -> "Start and end must differ"
                    else -> null
                }
                if (problem != null) error = problem
                else {
                    scope.launch {
                        val n = repo.addTask(name.trim())
                        repo.addRoutine(n.id, days.toSet(), f!!, t!!)
                    }
                    onDismiss()
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
