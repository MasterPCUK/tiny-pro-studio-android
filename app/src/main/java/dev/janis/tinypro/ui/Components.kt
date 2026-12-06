package dev.janis.tinypro.ui

import dev.janis.tinypro.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Accent = Color(0xFF7CF5C4)
val Mono = FontFamily.Monospace

@Composable
fun TinyTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color(0xFF00231A),
            secondary = Color(0xFF9DB4FF),
            background = Color(0xFF0F1115),
            surface = Color(0xFF0F1115),
            surfaceVariant = Color(0xFF1A1F27),
            surfaceContainer = Color(0xFF161A21),
            surfaceContainerHigh = Color(0xFF1C2129),
            error = Color(0xFFFF8A80),
            // Brand the M3 container roles (nav indicator, FAB, pairing card) green, not default purple.
            primaryContainer = Color(0xFF0F4D3B),
            onPrimaryContainer = Color(0xFFB6FFE2),
            secondaryContainer = Color(0xFF243A33),
            onSecondaryContainer = Color(0xFFCFF7E8),
            tertiary = Color(0xFF9DB4FF),
            surfaceContainerHighest = Color(0xFF262C36),
            outline = Color(0xFF5A6472),
            outlineVariant = Color(0xFF2E3540),
            errorContainer = Color(0xFF5C1A17),
            // Snackbars: light neutral instead of Material's default lavender.
            inverseSurface = Color(0xFFDDE5E1),
            inverseOnSurface = Color(0xFF1A1F27),
            inversePrimary = Color(0xFF006C4F),
            onErrorContainer = Color(0xFFFFDAD6),
        ),
        content = content,
    )
}

@Composable
fun Section(title: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = Accent, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
fun KeyValue(key: String, value: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth()) {
        Text(key, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f), fontSize = 14.sp)
        Text(value, fontFamily = if (mono) Mono else null, modifier = Modifier.weight(0.6f), fontSize = 14.sp)
    }
}

@Composable
fun Dropdown(
    label: String, value: String, options: List<String>, enabled: Boolean = true,
    /** Friendly text for a raw firmware value; the raw value is shown under it in the menu. */
    display: (String) -> String = { it },
    onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val a11y = stringResource(R.string.common_label_value, label, display(value.ifBlank { "—" }))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(0.4f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        Box(Modifier.weight(0.6f)) {
            OutlinedButton(
                onClick = { open = true }, enabled = enabled && options.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = a11y
                    role = Role.DropdownList
                },
            ) {
                Text(value.ifBlank { "—" }.let(display), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Icon(Icons.Filled.ArrowDropDown, null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { o ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(display(o), fontWeight = if (o == value) FontWeight.Bold else null)
                                if (display(o) != o) Text(o, fontFamily = Mono, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        },
                        onClick = { open = false; onSelect(o) },
                    )
                }
            }
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, hint: String? = null, onChange: (Boolean) -> Unit) {
    // The whole row toggles (bigger target, one TalkBack stop).
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 14.sp)
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

fun hexValid(s: String, bytes: Int?) =
    s.isNotEmpty() && s.length % 2 == 0 && s.all { it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' } &&
        (bytes == null || s.length == bytes * 2)

@Composable
fun CardSettingsHelp(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.card_help_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.card_help_uid),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(R.string.card_help_atqa_sak),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(R.string.card_help_sakmode),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(R.string.card_help_uidmode),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_got_it)) } },
    )
}

/** Eight slot dots: read slots filled, the one being read pulses, the rest outlined. */
@Composable
fun SlotScanDots(current: Int?, count: Int, modifier: Modifier = Modifier) {
    val pulse by rememberInfiniteTransition(label = "scan").animateFloat(
        initialValue = 0.35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(450), RepeatMode.Reverse), label = "pulse",
    )
    val a11y = current?.let { stringResource(R.string.scan_dots_reading_slot, it, count) } ?: stringResource(R.string.scan_dots_reading_slots)
    Row(
        modifier.semantics { contentDescription = a11y },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (i in 1..count) {
            val done = current != null && i < current
            val now = i == current
            val fg = MaterialTheme.colorScheme.onPrimaryContainer
            Box(
                Modifier.defaultMinSize(26.dp, 26.dp)
                    .graphicsLayer { alpha = if (now) pulse else 1f; val sc = if (now) 1.1f else 1f; scaleX = sc; scaleY = sc }
                    .clip(CircleShape)
                    .background(if (done || now) Accent else Color.Transparent)
                    .border(1.5.dp, if (done || now) Accent else fg.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "$i", fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    color = if (done || now) Color(0xFF00231A) else fg.copy(alpha = 0.6f),
                )
            }
        }
    }
}
