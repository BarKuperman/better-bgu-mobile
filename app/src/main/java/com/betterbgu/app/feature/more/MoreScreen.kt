package com.betterbgu.app.feature.more

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.Settings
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.bgu4u.BguCampus
import com.betterbgu.app.ui.theme.GezerIcons
import com.betterbgu.app.ui.theme.ReadableWidthContainer
import com.betterbgu.app.ui.theme.appScaffoldContentWindowInsets

private enum class MoreRowPosition {
    SINGLE,
    FIRST,
    MIDDLE,
    LAST,
}

private fun moreRowShape(position: MoreRowPosition): RoundedCornerShape = when (position) {
    MoreRowPosition.SINGLE -> RoundedCornerShape(20.dp)
    MoreRowPosition.FIRST -> RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 20.dp,
        bottomStart = 6.dp,
        bottomEnd = 6.dp,
    )
    MoreRowPosition.MIDDLE -> RoundedCornerShape(6.dp)
    MoreRowPosition.LAST -> RoundedCornerShape(
        topStart = 6.dp,
        topEnd = 6.dp,
        bottomStart = 20.dp,
        bottomEnd = 20.dp,
    )
}

/**
 * Root `More` hub screen hosting BGU academic tools (`Exams`, `Grades`, `Historical Distributions`)
 * and app preferences (`Settings`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(
    activeCampus: BguCampus,
    onOpenExams: () -> Unit,
    onOpenGrades: () -> Unit,
    onOpenHistoricalDistributions: () -> Unit,
    onOpenWhatIfCalculator: () -> Unit = {},
    onOpenSettings: () -> Unit,
) {
    val campusName = when (activeCampus) {
        BguCampus.EILAT -> "Eilat"
        BguCampus.BEER_SHEVA -> "Beer-Sheva"
    }

    Scaffold(
        contentWindowInsets = appScaffoldContentWindowInsets(),
        topBar = {
            Column(Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 76.dp)
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "More",
                        style = MaterialTheme.typography.headlineLarge,
                    )
                }
            }
        },
    ) { innerPadding ->
        ReadableWidthContainer(
            maxWidth = 760.dp,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "academic_tools_section") {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "ACADEMIC TOOLS",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        )

                        MoreToolRow(
                            title = "Exams",
                            subtitle = "Upcoming schedule & Gezer",
                            icon = GezerIcons.CarrotOutlined,
                            tint = Color(0xFFF47B20),
                            position = MoreRowPosition.FIRST,
                            onClick = onOpenExams,
                        )

                        MoreToolRow(
                            title = "Grades",
                            subtitle = "BGU4U grades, GPA & transcripts",
                            icon = Icons.Outlined.Grade,
                            tint = Color(0xFF2563EB),
                            position = MoreRowPosition.MIDDLE,
                            onClick = onOpenGrades,
                        )

                        MoreToolRow(
                            title = "Historical Distributions",
                            subtitle = "Grade histograms · $campusName",
                            icon = Icons.Outlined.BarChart,
                            tint = Color(0xFF0E6774),
                            position = MoreRowPosition.MIDDLE,
                            onClick = onOpenHistoricalDistributions,
                        )

                        MoreToolRow(
                            title = "What-If Calculator",
                            subtitle = "Simulate grades, credits & GPA",
                            icon = Icons.Outlined.Calculate,
                            tint = Color(0xFF7C3AED),
                            position = MoreRowPosition.LAST,
                            onClick = onOpenWhatIfCalculator,
                        )
                    }
                }

                item(key = "app_section") {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "APP",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        )

                        MoreToolRow(
                            title = "Settings",
                            subtitle = "Account, appearance, notifications & storage",
                            icon = Icons.Outlined.Settings,
                            tint = MaterialTheme.colorScheme.primary,
                            position = MoreRowPosition.SINGLE,
                            onClick = onOpenSettings,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreToolRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    position: MoreRowPosition,
    onClick: () -> Unit,
) {
    val shape = moreRowShape(position)
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    Surface(
        onClick = onClick,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(tint.copy(alpha = if (isDark) 0.18f else 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
