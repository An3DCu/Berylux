package com.anadcurukovic.berylux.feature.rivals

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.anadcurukovic.berylux.core.designsystem.Berylux
import com.anadcurukovic.berylux.core.designsystem.BeryluxType
import com.anadcurukovic.berylux.core.designsystem.CaseCardShape
import com.anadcurukovic.berylux.core.designsystem.hud
import com.anadcurukovic.berylux.core.model.Detective
import com.anadcurukovic.berylux.core.ui.SigilAvatar
import com.anadcurukovic.berylux.core.ui.noConnectionLine
import com.anadcurukovic.berylux.core.ui.serverTroubleLine
import com.anadcurukovic.berylux.core.ui.tooManyTriesLine
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The Detectives tab's sheet: the switch with what it shows others, and the server's week. */
@Composable
internal fun DetectivesHead(detectives: Detectives, onBoardSwitch: (Boolean) -> Unit) {
    val colors = Berylux.colors
    val formatter = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = detectives.onBoard,
                    role = Role.Switch,
                    onValueChange = onBoardSwitch,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.rivals_on_board).hud(),
                style = BeryluxType.Button,
                color = colors.onBackground,
                modifier = Modifier.weight(1f),
            )
            // The row takes the tap and reads as one switch: the switch itself only draws.
            Switch(
                checked = detectives.onBoard,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = colors.accent,
                    checkedThumbColor = colors.background,
                    uncheckedTrackColor = colors.background,
                    uncheckedThumbColor = colors.onBackgroundFaded,
                    uncheckedBorderColor = colors.line,
                ),
            )
        }
        Text(
            text = stringResource(R.string.rivals_on_board_line),
            style = BeryluxType.Text,
            color = colors.onBackgroundFaded,
        )
        val board = detectives.board
        if (board is DetectivesBoard.Shown) {
            Text(
                text = stringResource(R.string.rivals_week, formatter.format(board.board.weekStart)),
                style = BeryluxType.Text,
                color = colors.onBackground,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/** The board's rows, or what stands in for them. Rows are told apart by place: two detectives can share a name. */
internal fun LazyListScope.detectiveRows(board: DetectivesBoard) {
    when (board) {
        DetectivesBoard.Loading -> item(key = "loading") {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        DetectivesBoard.NoConnection -> item(key = "line") { BoardLine(noConnectionLine()) }
        is DetectivesBoard.TooMany -> item(key = "line") { BoardLine(tooManyTriesLine(board.waitSeconds)) }
        DetectivesBoard.ServerTrouble -> item(key = "line") { BoardLine(serverTroubleLine()) }
        is DetectivesBoard.Shown -> {
            val rows = board.board.rows
            if (rows.isEmpty()) item(key = "line") { BoardLine(stringResource(R.string.rivals_board_empty)) }
            items(rows, key = { "place-${it.place}" }) { DetectiveRowCard(it) }
            board.board.yoursBelow?.let { yours ->
                item(key = "gap") { DashedLine() }
                item(key = "yours") { DetectiveRowCard(yours) }
            }
        }
    }
}

@Composable
private fun BoardLine(text: String) {
    Text(
        text = text,
        style = BeryluxType.Text,
        color = Berylux.colors.onBackground,
        // Read once as it appears: offline it comes up to 20 seconds after the tab opens.
        modifier = Modifier
            .padding(vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** A detective's row: the bots' row with the sigil beside the name. Yours is a sheet of paper. */
@Composable
private fun DetectiveRowCard(row: Detective) {
    val colors = Berylux.colors
    val sheet = if (row.isYou) colors.paper else colors.raised
    val text = if (row.isYou) colors.ink else colors.onBackground
    val stacked = LocalDensity.current.fontScale >= STACK_FROM_FONT_SCALE
    val lux: @Composable () -> Unit = {
        Text(stringResource(R.string.rivals_lux, row.lux).hud(), style = BeryluxType.Number, color = text)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(sheet, CaseCardShape)
            .semantics(mergeDescendants = true) {}
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Past 9th the place takes the room it needs: 73 stays on one line at 200% text.
        Text("${row.place}", style = BeryluxType.Subheading, color = text, modifier = Modifier.widthIn(min = 28.dp))
        SigilAvatar(seed = row.sigilSeed, size = 32.dp, background = if (row.isYou) colors.paperShade else sheet)
        Column(Modifier.weight(1f)) {
            Text(
                text = if (row.isYou) stringResource(R.string.rivals_you) else row.name,
                style = BeryluxType.Title,
                color = text,
            )
            if (stacked) lux()
        }
        if (!stacked) lux()
    }
}

/** Between the 50th and your own row further down. */
@Composable
private fun DashedLine() {
    val color = Berylux.colors.line
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val y = size.height / 2
        drawLine(
            color = color,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
        )
    }
}
