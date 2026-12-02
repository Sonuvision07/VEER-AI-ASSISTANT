package app.shilex.android.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.shilex.android.memory.MemoryRules
import app.shilex.android.memory.MemoryStore
import app.shilex.android.memory.Note
import java.text.SimpleDateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Locale

/** Search, inspect and edit the encrypted memories saved on this phone. */
@Composable
fun MemoryScreen() {
    val context = LocalContext.current
    val store = remember { MemoryStore(context) }
    var notes by remember { mutableStateOf(store.notes().sortedByDescending { it.atMillis }) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("all") }
    var editing by remember { mutableStateOf<Note?>(null) }
    var deleting by remember { mutableStateOf<Note?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }

    val visible = remember(notes, query, category) {
        val scoped = if (category == "all") notes else notes.filter { it.category == category }
        MemoryRules.find(query, scoped, MemoryRules.MAX_NOTES)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Memory", style = MaterialTheme.typography.headlineSmall)
            if (notes.isNotEmpty()) TextButton(onClick = { confirmClearAll = true }) { Text("Forget all") }
        }
        Text(
            "Your saved memories are encrypted and stay on this phone.",
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Search memories") },
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            (listOf("all") + MemoryRules.CATEGORIES.sorted()).forEach { item ->
                FilterChip(
                    selected = category == item,
                    onClick = { category = item },
                    label = { Text(if (item == "all") "All" else item.replaceFirstChar { it.uppercase() }) },
                )
            }
        }
        Text(
            "${visible.size} of ${notes.size} memories",
            style = MaterialTheme.typography.labelMedium,
            color = Muted,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        if (visible.isEmpty()) {
            Text(
                if (notes.isEmpty()) "Nothing saved yet. Tell VEER an important fact to remember."
                else "No matching memories. Try another search or category.",
                style = MaterialTheme.typography.bodyMedium,
                color = Muted,
                modifier = Modifier.padding(top = 16.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(visible, key = { it.atMillis }) { note ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    note.category.replaceFirstChar { it.uppercase() },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    DATE.format(Date(note.atMillis)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Muted,
                                )
                            }
                            Text(note.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { deleting = note }) { Text("Forget") }
                                TextButton(onClick = { editing = note }) { Text("Edit") }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text("Forget all memories?") },
            text = { Text("This permanently deletes all saved memories from this phone. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    store.clearNotes()
                    notes = emptyList()
                    query = ""
                    category = "all"
                    confirmClearAll = false
                }) { Text("Forget all") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) { Text("Cancel") }
            },
        )
    }

    deleting?.let { note ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Forget this memory?") },
            text = { Text(note.text) },
            confirmButton = {
                TextButton(onClick = {
                    if (store.deleteNote(note.atMillis)) {
                        notes = store.notes().sortedByDescending { it.atMillis }
                    }
                    deleting = null
                }) { Text("Forget") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("Cancel") }
            },
        )
    }

    editing?.let { original ->
        var draft by remember(original.atMillis) { mutableStateOf(original.text) }
        var draftCategory by remember(original.atMillis) { mutableStateOf(original.category) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit memory") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(MemoryRules.MAX_LENGTH) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Memory") },
                    )
                    Text("Category", style = MaterialTheme.typography.labelMedium)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MemoryRules.CATEGORIES.sorted().forEach { item ->
                            FilterChip(
                                selected = draftCategory == item,
                                onClick = { draftCategory = item },
                                label = { Text(item.replaceFirstChar { it.uppercase() }) },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (store.editNote(original.atMillis, draft, draftCategory)) {
                        notes = store.notes().sortedByDescending { it.atMillis }
                        editing = null
                    }
                }, enabled = draft.isNotBlank() && draft.length <= MemoryRules.MAX_LENGTH) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) { Text("Cancel") }
            },
        )
    }
}

private val DATE = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
