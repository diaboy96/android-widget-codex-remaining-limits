package app.codexusage.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.codexusage.R
import app.codexusage.ui.theme.LocalLevelColors
import app.codexusage.widget.LimitKind
import app.codexusage.widget.LimitRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
            }
        },
    )
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp).semantics { heading() },
    )
}

/** Usage card for one limit: remaining percentage, bar, countdown and exact reset time. */
@Composable
fun LimitCard(row: LimitRow, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val levels = LocalLevelColors.current
    val numeric = row.kind == LimitKind.AVAILABLE || row.kind == LimitKind.EXHAUSTED
    SectionCard(modifier.clearAndSetSemantics { contentDescription = UsageText.rowDescription(context, row) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                UsageText.rowLabel(context, row),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            UsageText.levelWord(context, row)?.let {
                Text(it, color = levels.of(row.level), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
            }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                UsageText.value(context, row),
                style = if (numeric) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleMedium,
                fontWeight = if (numeric) FontWeight.SemiBold else FontWeight.Normal,
                color = if (numeric) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (numeric) {
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.remaining_suffix),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
        }
        if (numeric) LinearProgressIndicator(
            progress = { row.fraction },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = levels.of(row.level),
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        if (numeric) {
            Text(UsageText.countdown(context, row.countdown), style = MaterialTheme.typography.bodyMedium)
            row.resetAtEpochSec?.let {
                Text(
                    stringResource(R.string.reset_at, UsageText.resetDateTime(context, it)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (row.kind == LimitKind.NOT_IN_PLAN) {
            Text(stringResource(R.string.status_not_in_plan_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (row.kind == LimitKind.UNAVAILABLE) {
            Text(stringResource(R.string.status_unavailable_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun LabeledValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun VSpace(h: Int = 12) = Spacer(Modifier.height(h.dp))
