package app.netalizer.ui.screens.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.netalizer.R
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.material3.IconButton
import app.netalizer.ui.components.TopLevelAppBar
import app.netalizer.ui.navigation.Tool

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsScreen(
    onOpenTool: (Tool) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit = {},
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopLevelAppBar(stringResource(R.string.nav_tools), onOpenSettings, scrollBehavior) {
                IconButton(onClick = onOpenHistory, modifier = Modifier.testTag("open_history")) {
                    Icon(painterResource(R.drawable.ic_history), stringResource(R.string.history))
                }
            }
        },
    ) { padding ->
        EqualHeightGrid(
            minCellWidth = 168.dp,
            spacing = 12.dp,
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .testTag("tools_grid"),
        ) {
            Tool.entries.forEach { tool ->
                ToolCard(tool = tool, onClick = { onOpenTool(tool) })
            }
        }
    }
}

/**
 * Grid where every cell gets the height of the tallest one (at the current column width), so
 * cards stay uniform whatever the description length, language or font scale.
 */
@Composable
private fun EqualHeightGrid(
    minCellWidth: Dp,
    spacing: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val width = constraints.maxWidth
        val columns = ((width + gap) / (minCellWidth.roundToPx() + gap)).coerceAtLeast(1)
        val cellWidth = (width - gap * (columns - 1)) / columns
        val cellHeight = measurables.maxOfOrNull { it.maxIntrinsicHeight(cellWidth) } ?: 0
        val placeables = measurables.map { it.measure(Constraints.fixed(cellWidth, cellHeight)) }
        val rows = (placeables.size + columns - 1) / columns
        val height = if (rows == 0) 0 else rows * cellHeight + (rows - 1) * gap
        // Report at least the min height so the parent doesn't center us; cells stay top-aligned.
        layout(width, maxOf(height, constraints.minHeight)) {
            placeables.forEachIndexed { i, p ->
                p.place((i % columns) * (cellWidth + gap), (i / columns) * (cellHeight + gap))
            }
        }
    }
}

@Composable
private fun ToolCard(tool: Tool, onClick: () -> Unit) {
    ElevatedCard(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 136.dp).testTag("tool_${tool.name}"),
    ) {
        Column(Modifier.padding(16.dp)) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(painterResource(tool.icon), contentDescription = null)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(tool.title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(tool.description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
