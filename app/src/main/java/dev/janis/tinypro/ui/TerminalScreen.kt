package dev.janis.tinypro.ui

import dev.janis.tinypro.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.janis.tinypro.AppViewModel
import dev.janis.tinypro.device.Dir

private val quick = listOf("VERSION?", "HELP", "CONFIG?", "UID?", "SETTING?", "MEMSIZE?", "RSSI?", "CHARGING?", "LOGMEM?", "SYSTICK?")

@Composable
fun TerminalScreen(vm: AppViewModel) {
    val lines by vm.term.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    val history = remember { mutableListOf<String>() }
    val listState = rememberLazyListState()

    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) listState.animateScrollToItem(lines.size - 1) }

    fun send(c: String) {
        val cmd = c.trim(); if (cmd.isEmpty()) return
        history.remove(cmd); history.add(cmd)
        vm.terminal(cmd); input = ""
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        SelectionContainer(Modifier.weight(1f)) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
                items(lines) { l ->
                    val (prefix, color) = when (l.dir) {
                        Dir.TX -> "› " to Accent
                        Dir.RX -> "  " to MaterialTheme.colorScheme.onSurface
                        Dir.INFO -> "· " to MaterialTheme.colorScheme.secondary
                        Dir.ERR -> "! " to MaterialTheme.colorScheme.error
                    }
                    Text(prefix + l.text, fontFamily = Mono, style = MaterialTheme.typography.bodySmall, color = color)
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            quick.forEach { q -> AssistChip(onClick = { send(q) }, label = { Text(q, style = MaterialTheme.typography.bodySmall, fontFamily = Mono) }) }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = vm::clearTerm) { Icon(Icons.Filled.DeleteSweep, stringResource(R.string.terminal_clear), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                placeholder = { Text(stringResource(R.string.terminal_placeholder)) }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Send, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onSend = { send(input) }),
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { send(input) }) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.terminal_send), tint = Accent) }
        }
    }
}
