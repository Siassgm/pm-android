package pm.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pm.PmApp
import pm.data.Repository
import planner.EligibleItem
import planner.Node
import planner.progress
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repo = (application as PmApp).repo
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { AppScreen(repo) } } }
    }
}

private enum class Section(val label: String) { ELIGIBLE("Eligible"), TIMELINE("Timeline"), PROJECTS("Projects") }

@Composable
fun AppScreen(repo: Repository) {
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf(Section.ELIGIBLE) }
    var offerProject by remember { mutableStateOf<String?>(null) }
    val nodes by repo.observeNodes().collectAsState(initial = emptyList())

    // One place for ticking, so both tabs get the "project complete" offer.
    val toggleDone: (Node, Boolean) -> Unit = { n, done ->
        scope.launch { offerProject = repo.setDone(n.id, done) }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TabRow(selectedTabIndex = section.ordinal) {
            Section.values().forEach { s ->
                Tab(selected = section == s, onClick = { section = s }, text = { Text(s.label) })
            }
        }
        when (section) {
            Section.ELIGIBLE -> EligibleTab(repo, nodes, toggleDone)
            Section.TIMELINE -> TimelineTab(repo, nodes)
            Section.PROJECTS -> ProjectsTab(repo, nodes, toggleDone)
        }
    }

    offerProject?.let { pid ->
        AlertDialog(
            onDismissRequest = { offerProject = null },
            title = { Text("Project complete!") },
            text = { Text(nodes.firstOrNull { it.id == pid }?.title ?: "") },
            confirmButton = { TextButton({ scope.launch { repo.setDone(pid, true) }; offerProject = null }) { Text("Mark done") } },
            dismissButton = { TextButton({ offerProject = null }) { Text("Not now") } },
        )
    }
}

@Composable
private fun EligibleTab(repo: Repository, nodes: List<Node>, toggleDone: (Node, Boolean) -> Unit) {
    var showDone by remember { mutableStateOf(false) }
    val eligibleItems by produceState(emptyList<EligibleItem>(), nodes) { value = repo.eligible() }
    val done = remember(nodes) { nodes.filter { it.doneAt != null }.sortedByDescending { it.doneAt } }
    val titles = remember(nodes) { nodes.associate { it.id to it.title } }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (eligibleItems.isEmpty()) item { Text("Nothing to do. Add tasks in Projects.", Modifier.padding(vertical = 16.dp)) }
        items(eligibleItems, key = { it.node.id }) { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = false, onCheckedChange = { toggleDone(item.node, true) })
                Text(item.node.title + if (item.carriedOver) "  (carried over)" else "")
            }
        }
        completedSection(done, titles, showDone, { showDone = !showDone }, toggleDone)
    }
}

private data class TreeRow(val node: Node, val depth: Int, val hasChildren: Boolean)

private fun flatten(nodes: List<Node>, collapsed: Set<String>): List<TreeRow> {
    val byParent = nodes.groupBy { it.parentId }
    val out = mutableListOf<TreeRow>()
    fun walk(parent: String?, depth: Int) {
        for (n in (byParent[parent] ?: emptyList()).sortedBy { it.order }) {
            val kids = byParent[n.id]?.isNotEmpty() == true
            out += TreeRow(n, depth, kids)
            if (kids && n.id !in collapsed) walk(n.id, depth + 1)
        }
    }
    walk(null, 0)
    return out
}

@Composable
private fun ProjectsTab(repo: Repository, nodes: List<Node>, toggleDone: (Node, Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    val collapsed = remember { mutableStateListOf<String>() }
    var addChildTo by remember { mutableStateOf<Node?>(null) }
    var deleting by remember { mutableStateOf<Node?>(null) }
    var showDone by remember { mutableStateOf(false) }
    val visible = remember(nodes) { visibleNodes(nodes) }
    val done = remember(nodes) { nodes.filter { it.doneAt != null }.sortedByDescending { it.doneAt } }
    val titles = remember(nodes) { nodes.associate { it.id to it.title } }
    val rows = remember(visible, collapsed.toList()) { flatten(visible, collapsed.toSet()) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(title, { title = it }, Modifier.weight(1f), singleLine = true, label = { Text("New task or project") })
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                val t = title.trim()
                if (t.isNotEmpty()) { title = ""; scope.launch { repo.addTask(t) } }
            }) { Text("Add") }
        }
        LazyColumn {
            items(rows, key = { it.node.id }) { r ->
                val isCollapsed = r.node.id in collapsed
                Row(Modifier.fillMaxWidth().padding(start = (r.depth * 20).dp), verticalAlignment = Alignment.CenterVertically) {
                    if (r.hasChildren) {
                        Text(if (isCollapsed) "▸" else "▾",
                            Modifier.clickable { if (isCollapsed) collapsed.remove(r.node.id) else collapsed.add(r.node.id) }.padding(8.dp))
                    } else Spacer(Modifier.width(32.dp))
                    Checkbox(checked = r.node.doneAt != null, onCheckedChange = { toggleDone(r.node, it) })
                    val (doneCount, total) = progress(nodes, r.node.id)
                    Text(r.node.title + if (total > 0) "  ($doneCount/$total)" else "", Modifier.weight(1f),
                        textDecoration = if (r.node.doneAt != null) TextDecoration.LineThrough else null)
                    TextButton(onClick = { addChildTo = r.node }) { Text("+") }
                    TextButton(onClick = { deleting = r.node }) { Text("✕") }
                }
            }
            completedSection(done, titles, showDone, { showDone = !showDone }, toggleDone)
        }
    }

    addChildTo?.let { parent ->
        var sub by remember(parent.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addChildTo = null },
            title = { Text("Add subtask to \"${parent.title}\"") },
            text = { OutlinedTextField(sub, { sub = it }, singleLine = true, label = { Text("Subtask") }) },
            confirmButton = {
                TextButton({
                    val t = sub.trim()
                    if (t.isNotEmpty()) { collapsed.remove(parent.id); scope.launch { repo.addTask(t, parent.id) } }
                    addChildTo = null
                }) { Text("Add") }
            },
            dismissButton = { TextButton({ addChildTo = null }) { Text("Cancel") } },
        )
    }
    deleting?.let { n ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"${n.title}\"?") },
            text = { Text("Its subtasks and schedule entries are deleted too.") },
            confirmButton = { TextButton({ scope.launch { repo.deleteNode(n.id) }; deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } },
        )
    }
}

/** Undone tasks plus any done ancestor that still has undone work below it; everything else is under Completed. */
private fun visibleNodes(nodes: List<Node>): List<Node> {
    val byId = nodes.associateBy { it.id }
    val keep = mutableSetOf<String>()
    for (n in nodes) if (n.doneAt == null) {
        var cur: Node? = n
        while (cur != null && keep.add(cur.id)) cur = cur.parentId?.let { byId[it] }
    }
    return nodes.filter { it.id in keep }
}

private val DATE_FMT = DateTimeFormatter.ofPattern("d MMM yyyy")

/** Collapsible Completed list shared by both tabs: newest first, with completion date and parent project. */
private fun LazyListScope.completedSection(
    done: List<Node>, titles: Map<String, String>, expanded: Boolean,
    onToggleExpanded: () -> Unit, toggleDone: (Node, Boolean) -> Unit,
) {
    item(key = "completed-header") {
        TextButton(onClick = onToggleExpanded) { Text("Completed (${done.size})  " + if (expanded) "▾" else "▸") }
    }
    if (expanded) items(done, key = { "done-" + it.id }) { n ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = true, onCheckedChange = { toggleDone(n, false) })
            Column {
                Text(n.title, textDecoration = TextDecoration.LineThrough)
                val date = n.doneAt?.atZone(ZoneId.systemDefault())?.format(DATE_FMT) ?: ""
                val parent = n.parentId?.let { titles[it] }
                Text(listOfNotNull(date, parent).joinToString(" · "), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
