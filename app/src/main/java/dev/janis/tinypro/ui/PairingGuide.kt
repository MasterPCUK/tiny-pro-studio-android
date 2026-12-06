package dev.janis.tinypro.ui

import dev.janis.tinypro.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.runtime.getValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.janis.tinypro.transport.PairStep

private val steps = listOf(
    R.string.pairing_step_unplug,
    R.string.pairing_step_wake,
    R.string.pairing_step_tap_device,
    R.string.pairing_step_hold_a,
    R.string.pairing_step_confirm,
    R.string.pairing_step_release,
)

/** First-run / on-demand explanation of the Tiny Pro's unusual pairing procedure. */
@Composable
fun PairingGuide(failed: Boolean, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (failed) stringResource(R.string.pairing_failed_title) else stringResource(R.string.pairing_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (failed) Text(
                    stringResource(R.string.pairing_failed_body),
                    color = MaterialTheme.colorScheme.error,
                )
                Text(stringResource(R.string.pairing_once), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                steps.forEachIndexed { i, t ->
                    Row {
                        Text(stringResource(R.string.pairing_step_number, i + 1), fontWeight = FontWeight.Bold, color = Accent, modifier = Modifier.width(22.dp))
                        Text(stringResource(t), fontSize = 14.sp)
                    }
                }
                ButtonsDiagram(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 4.dp))
                Text(
                    stringResource(R.string.pairing_still_failing),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(stringResource(R.string.pairing_without_bluetooth), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_got_it)) } },
    )
}

/** Live instructions while BleTransport is bonding. */
@Composable
fun PairingCard(step: PairStep) {
    if (step == PairStep.Failed) return
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (step) {
                is PairStep.HoldButton -> {
                    Text(stringResource(R.string.pairing_card_hold_title), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(stringResource(R.string.pairing_card_hold_body, step.secondsLeft))
                    ButtonsDiagram(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp))
                }
                PairStep.Confirm -> {
                    Text(stringResource(R.string.pairing_card_confirm_title), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(stringResource(R.string.pairing_card_confirm_body))
                    ButtonsDiagram(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp))
                }
                PairStep.Failed -> {}
            }
        }
    }
}

/**
 * Schematic of the Tiny's two buttons seen from the front: A (left) with a pulsing
 * "hold" ring, B (right) plain. Deliberately not a drawing of the case.
 */
@Composable
fun ButtonsDiagram(modifier: Modifier = Modifier) {
    val ring by rememberInfiniteTransition(label = "hold").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Restart), label = "ring",
    )
    val body = MaterialTheme.colorScheme.surfaceContainerHighest
    val edge = MaterialTheme.colorScheme.outline
    val a11y = stringResource(R.string.pairing_diagram_description)
    Column(
        modifier.semantics(mergeDescendants = true) {
            contentDescription = a11y
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(width = 200.dp, height = 96.dp)
                .clip(RoundedCornerShape(24.dp)).background(body)
                .border(1.dp, edge, RoundedCornerShape(24.dp)),
        ) {
            Canvas(Modifier.matchParentSize()) {
                val r = 22.dp.toPx()
                val a = Offset(size.width * 0.28f, size.height / 2)
                val b = Offset(size.width * 0.72f, size.height / 2)
                // expanding "hold" ring around A
                drawCircle(Accent.copy(alpha = (1f - ring) * 0.7f), radius = r + 18.dp.toPx() * ring, center = a, style = Stroke(3.dp.toPx()))
                drawCircle(Accent, radius = r, center = a)
                drawCircle(edge, radius = r, center = b, style = Stroke(2.dp.toPx()))
            }
            Row(Modifier.matchParentSize(), verticalAlignment = Alignment.CenterVertically) {
                Text("A", Modifier.weight(0.56f), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color(0xFF00231A))
                Text("B", Modifier.weight(0.44f).padding(end = 12.dp), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.width(200.dp).padding(top = 4.dp)) {
            Text(stringResource(R.string.pairing_diagram_hold), Modifier.weight(0.56f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = Accent)
            Text("", Modifier.weight(0.44f))
        }
        Text(stringResource(R.string.pairing_diagram_caption), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
