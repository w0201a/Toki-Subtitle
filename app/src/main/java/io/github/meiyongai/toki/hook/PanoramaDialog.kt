package io.github.meiyongai.toki.subtitle.hook

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.meiyongai.toki.subtitle.R
import kotlinx.coroutines.*

@Composable
internal fun PanoramaDialog(source: () -> PanoramaFeed.Album?, onClose: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val album = remember(source) { source() }
    val parts = album?.parts.orEmpty()
    val available = remember(album) { parts.filter { it.sources.isNotEmpty() }.map { it.index }.toSet() }
    var selected by remember(album) { mutableStateOf(available) }
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var message by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val complete = message == R.string.panorama_done
    val running = job != null
    val ready = available.size >= 2 && !complete && message != R.string.panorama_changed
    fun close() { job?.cancel(); onClose() }
    AlertDialog(
        modifier = Modifier.testTag("host-panorama"),
        onDismissRequest = ::close,
        title = { Text(stringResource(R.string.panorama_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (message != 0) Text(stringResource(message),
                    color = if (complete) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                if (available.size < 2) Text(stringResource(R.string.panorama_empty))
                if (running) {
                    Text(stringResource(R.string.panorama_progress, progress, selected.size))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else if (ready) {
                    Text(stringResource(R.string.panorama_hint), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { selected = if (selected == available) emptySet() else available }) {
                        Text(stringResource(if (selected == available) R.string.panorama_none else R.string.panorama_all))
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                        items(parts, key = { it.index }) { part ->
                            val enabled = part.index in available
                            val checked = part.index in selected
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(checked, enabled, Role.Checkbox) {
                                    selected = if (it) selected + part.index else selected - part.index
                                }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Checkbox(checked, onCheckedChange = null, enabled = enabled)
                                Text(stringResource(if (enabled) R.string.panorama_segment else R.string.panorama_unavailable,
                                    part.index + 1))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (ready && !running) Button(enabled = selected.size >= 2, onClick = {
                if (job != null || album == null) return@Button
                val fresh = source()
                if (fresh == null || !album.matches(fresh)) {
                    message = R.string.panorama_changed
                    return@Button
                }
                val chosen = fresh.selection(selected)
                message = 0
                progress = 0
                job = scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            val work = coroutineContext
                            PanoramaExport.save(app, chosen, active = { work.isActive }) { count ->
                                scope.launch { progress = count }
                            }
                        }
                        message = R.string.panorama_done
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        message = R.string.panorama_failed
                    } catch (_: OutOfMemoryError) {
                        message = R.string.panorama_failed
                    } finally { job = null }
                }
            }) { Text(stringResource(R.string.panorama_save, selected.size)) }
            else if (!running) TextButton(onClick = ::close) { Text(stringResource(R.string.common_close)) }
        },
        dismissButton = {
            if (ready || running) TextButton(onClick = ::close) { Text(stringResource(android.R.string.cancel)) }
        }
    )
}
