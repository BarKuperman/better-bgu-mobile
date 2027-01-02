package com.betterbgu.app.feature.settings

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.bgu4u.BguCampus
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.settings.AcademicYearFormat
import com.betterbgu.app.core.settings.AnnouncementNotificationScope
import com.betterbgu.app.core.settings.AppAccentColor
import com.betterbgu.app.core.settings.ExportFolderMode
import com.betterbgu.app.core.settings.ThemeMode
import com.betterbgu.app.core.storage.formatStorageBytes
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.swatchColor
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class ExpressiveRowPosition {
    SINGLE,
    FIRST,
    MIDDLE,
    LAST,
}

internal fun expressiveRowShape(position: ExpressiveRowPosition): RoundedCornerShape = when (position) {
    ExpressiveRowPosition.SINGLE -> RoundedCornerShape(20.dp)
    ExpressiveRowPosition.FIRST -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
    ExpressiveRowPosition.MIDDLE -> RoundedCornerShape(6.dp)
    ExpressiveRowPosition.LAST -> RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
}

internal data class SettingsCategoryVisual(
    val icon: ImageVector,
    val tint: Color,
)

internal fun SettingsCategory.visual(): SettingsCategoryVisual = when (this) {
    SettingsCategory.APPEARANCE -> SettingsCategoryVisual(Icons.Outlined.Palette, Color(0xFFF47B20))
    SettingsCategory.NOTIFICATIONS -> SettingsCategoryVisual(Icons.Outlined.NotificationsActive, Color(0xFF2563EB))
    SettingsCategory.STUDY -> SettingsCategoryVisual(Icons.Outlined.VideoLibrary, Color(0xFF7C3AED))
    SettingsCategory.STORAGE -> SettingsCategoryVisual(Icons.Outlined.Storage, Color(0xFF0D9488))
    SettingsCategory.ACCOUNT -> SettingsCategoryVisual(Icons.Outlined.Person, Color(0xFFE11D48))
}

@Composable
internal fun SettingsSectionHeader(
    title: String,
    trailing: String? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
internal fun ExpressiveRowCard(
    position: ExpressiveRowPosition,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = expressiveRowShape(position)
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }

    Surface(
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(shape)
                        .clickable(onClick = onClick)
                } else {
                    Modifier
                },
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
internal fun SettingsTonalIconBadge(
    icon: ImageVector,
    tint: Color,
    active: Boolean = false,
    large: Boolean = false,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val bgColor = if (active) {
        MaterialTheme.colorScheme.primary
    } else {
        tint.copy(alpha = if (isDark) 0.18f else 0.12f)
    }
    val fgColor = if (active) MaterialTheme.colorScheme.onPrimary else tint
    val boxSize = if (large) 40.dp else 36.dp
    val iconSize = if (large) 20.dp else 18.dp
    val corner = if (large) 14.dp else 12.dp

    Box(
        modifier = Modifier
            .size(boxSize)
            .clip(RoundedCornerShape(corner))
            .background(bgColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
internal fun SettingsNeutralIconBadge(
    icon: ImageVector,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun SettingsStatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
        )
    }
}

/**
 * Color-only pill segmented selector (no checkmarks; color fill indicates selection).
 */
@Composable
internal fun <T> SettingsSegmentedPillRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        )
                        .clickable { onSelect(value) }
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Color-only choice pill chip (no checkmarks).
 */
@Composable
internal fun SettingsChoicePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    position: ExpressiveRowPosition,
    iconTint: Color? = null,
) {
    ExpressiveRowCard(
        position = position,
        onClick = { onCheckedChange(!checked) },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (iconTint != null) {
                SettingsTonalIconBadge(icon = icon, tint = iconTint)
            } else {
                SettingsNeutralIconBadge(icon = icon)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
    }
}

@Composable
internal fun AccountHeroCard(
    username: String?,
    hasGezerId: Boolean,
    selected: Boolean,
    showChevron: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val connectedBg = if (isDark) Color(0xFF1A3A26) else Color(0xFFE6F4EA)
    val connectedFg = if (isDark) Color(0xFF81C995) else Color(0xFF1B7B34)
    val monogram = remember(username) { SettingsRules.deriveMonogram(username) }

    ExpressiveRowCard(
        position = ExpressiveRowPosition.SINGLE,
        selected = selected,
        onClick = onClick,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = monogram,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = username?.takeIf { it.isNotBlank() } ?: "Signed in",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showChevron) {
                    SettingsStatusPill(
                        text = if (hasGezerId) "ID Connected" else "ID Not Set",
                        containerColor = if (hasGezerId) connectedBg else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (hasGezerId) connectedFg else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = if (hasGezerId) "Account & Security · ID connected" else "Account & Security · ID not set",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (showChevron) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

// ============================================================================
// Category 1: Appearance
// ============================================================================

@Composable
internal fun AppearanceSettingsSection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    val settings = uiState.settings
    val supportsDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val usingDynamic = settings.dynamicColor && supportsDynamicColor

    val modeLabel = when (settings.themeMode) {
        ThemeMode.SYSTEM -> "System"
        ThemeMode.LIGHT -> "Light"
        ThemeMode.DARK -> "Dark"
    }
    val activeAccentLabel = if (usingDynamic) "Material You" else settings.accentColor.displayName

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Live Mini App Preview Card
        ExpressiveRowCard(position = ExpressiveRowPosition.SINGLE) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "LIVE PREVIEW",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    SettingsStatusPill(
                        text = buildString {
                            append(activeAccentLabel)
                            append(" · ")
                            append(if (settings.amoledDark) "AMOLED" else modeLabel)
                        },
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }

                // Miniature Better BGU course card on simulated app canvas
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.background,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(13.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.School,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(1.dp),
                            ) {
                                BidiText(
                                    text = "מבוא לבינה מלאכותית",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Lecture 8 · 42m remaining",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            SettingsStatusPill(
                                text = "Resume",
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.68f)
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
                }
            }
        }

        // Theme & Color Expressive Stack
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsSectionHeader(title = "Theme & Color")

            ExpressiveRowCard(position = ExpressiveRowPosition.FIRST) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Theme Mode",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = modeLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SettingsSegmentedPillRow(
                        options = listOf(
                            ThemeMode.SYSTEM to "System",
                            ThemeMode.LIGHT to "Light",
                            ThemeMode.DARK to "Dark",
                        ),
                        selected = settings.themeMode,
                        onSelect = viewModel::setThemeMode,
                    )
                }
            }

            ExpressiveRowCard(position = ExpressiveRowPosition.MIDDLE) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Accent Color",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (usingDynamic) "Wallpaper (Material You)" else settings.accentColor.displayName,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // All 7 accent swatches wrapped cleanly so full swatch names never truncate
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppAccentColor.entries.forEach { preset ->
                            val selected = !usingDynamic && settings.accentColor == preset
                            val shortName = if (preset == AppAccentColor.BGU_ORANGE) "BGU" else preset.displayName
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier
                                    .widthIn(min = 60.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { viewModel.setAccentColor(preset) }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .then(
                                            if (selected) {
                                                Modifier.border(
                                                    width = 2.dp,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    shape = CircleShape,
                                                )
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .padding(3.dp)
                                        .clip(CircleShape)
                                        .background(preset.swatchColor()),
                                )
                                Text(
                                    text = shortName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }

            SettingsSwitchRow(
                title = "Pure Black AMOLED",
                subtitle = "True #000000 canvas in dark mode",
                icon = Icons.Outlined.DarkMode,
                checked = settings.amoledDark,
                onCheckedChange = viewModel::setAmoledDark,
                position = if (supportsDynamicColor) ExpressiveRowPosition.MIDDLE else ExpressiveRowPosition.LAST,
            )

            if (supportsDynamicColor) {
                SettingsSwitchRow(
                    title = "Dynamic Color (Material You)",
                    subtitle = "Match system wallpaper colors",
                    icon = Icons.Outlined.Palette,
                    checked = settings.dynamicColor,
                    onCheckedChange = viewModel::setDynamicColor,
                    position = ExpressiveRowPosition.LAST,
                )
            }
        }

        // Display Format Stack
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsSectionHeader(title = "Display")

            ExpressiveRowCard(position = ExpressiveRowPosition.SINGLE) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SettingsNeutralIconBadge(icon = Icons.Outlined.CalendarToday)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Academic Year Format",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = when (settings.academicYearFormat) {
                                    AcademicYearFormat.HEBREW -> "Shown as תשפ\"ה · א' across Exams, Grades & What-If"
                                    AcademicYearFormat.GREGORIAN -> "Shown as 2025 · א' across Exams, Grades & What-If"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    SettingsSegmentedPillRow(
                        options = listOf(
                            AcademicYearFormat.HEBREW to "תשפ\"ה",
                            AcademicYearFormat.GREGORIAN to "2025",
                        ),
                        selected = settings.academicYearFormat,
                        onSelect = viewModel::setAcademicYearFormat,
                    )
                }
            }
        }
    }
}

// ============================================================================
// Category 2: Notifications & Alerts
// ============================================================================

@Composable
internal fun NotificationsSettingsSection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    val settings = uiState.settings
    var picking by remember { mutableStateOf(false) }
    if (picking) AnnouncementCoursePicker(settings, viewModel) { picking = false }
    var customIntervalTarget by remember { mutableStateOf<String?>(null) }
    val activeCount = SettingsRules.activeAlertsCount(settings)

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Quiet Hours Highlight Card
        SettingsSwitchRow(
            title = "Quiet Hours (00:00 – 06:00)",
            subtitle = "Pause overnight background checks; catch up after 06:00",
            icon = Icons.Outlined.Bedtime,
            iconTint = Color(0xFF6366F1),
            checked = settings.quietHoursEnabled,
            onCheckedChange = viewModel::setQuietHoursEnabled,
            position = ExpressiveRowPosition.SINGLE,
        )

        // Background Moodle Checks Stack
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsSectionHeader(
                title = "Background Moodle Checks",
                trailing = if (activeCount == 0) "All paused" else "$activeCount active",
            )

            NotificationChannelCard(
                position = ExpressiveRowPosition.FIRST,
                icon = Icons.Outlined.NotificationsActive,
                iconTint = Color(0xFFF47B20),
                title = "Course Announcements",
                summary = SettingsRules.formatIntervalSummary(
                    enabled = settings.announcementNotificationsEnabled,
                    minutes = settings.announcementCheckIntervalMinutes,
                    scopeLabel = when (settings.announcementNotificationScope) {
                        AnnouncementNotificationScope.SELECTED -> "Selected (${settings.selectedAnnouncementCourses.orEmpty().size})"
                        AnnouncementNotificationScope.STARRED -> "Starred"
                        AnnouncementNotificationScope.IN_PROGRESS -> "In Progress"
                    },
                ),
                enabled = settings.announcementNotificationsEnabled,
                onToggle = viewModel::setAnnouncementNotificationsEnabled,
                currentMinutes = settings.announcementCheckIntervalMinutes,
                onSelectMinutes = viewModel::setAnnouncementCheckIntervalMinutes,
                onOpenCustom = { customIntervalTarget = "announcements" },
                scope = settings.announcementNotificationScope,
                onSelectScope = viewModel::setAnnouncementNotificationScope,
                onPickCourses = { picking = true },
                extra = {
                    RecentAnnouncementChecks(settings.recentChecks)
                    AnnouncementAnalysisPanel(viewModel)
                },
            )

            NotificationChannelCard(
                position = ExpressiveRowPosition.MIDDLE,
                icon = Icons.Outlined.Forum,
                iconTint = Color(0xFF2563EB),
                title = "Watched Forums & Threads",
                summary = SettingsRules.formatIntervalSummary(
                    enabled = settings.forumNotificationsEnabled,
                    minutes = settings.forumCheckIntervalMinutes,
                ),
                enabled = settings.forumNotificationsEnabled,
                onToggle = viewModel::setForumNotificationsEnabled,
                currentMinutes = settings.forumCheckIntervalMinutes,
                onSelectMinutes = viewModel::setForumCheckIntervalMinutes,
                onOpenCustom = { customIntervalTarget = "forums" },
            )

            NotificationChannelCard(
                position = ExpressiveRowPosition.LAST,
                icon = Icons.Outlined.Grade,
                iconTint = Color(0xFF0D9488),
                title = "Grade & Feedback Updates",
                summary = SettingsRules.formatIntervalSummary(
                    enabled = settings.gradeNotificationsEnabled,
                    minutes = settings.gradeCheckIntervalMinutes,
                    scopeLabel = if (settings.gradeNotificationScope == AnnouncementNotificationScope.STARRED) {
                        "Starred"
                    } else {
                        "In Progress"
                    },
                ),
                enabled = settings.gradeNotificationsEnabled,
                onToggle = viewModel::setGradeNotificationsEnabled,
                currentMinutes = settings.gradeCheckIntervalMinutes,
                onSelectMinutes = viewModel::setGradeCheckIntervalMinutes,
                onOpenCustom = { customIntervalTarget = "grades" },
                scope = settings.gradeNotificationScope,
                onSelectScope = viewModel::setGradeNotificationScope,
            )
        }

        // On-Device Deadline Reminders
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsSectionHeader(title = "On-Device Reminders")

            ExpressiveRowCard(position = ExpressiveRowPosition.SINGLE) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SettingsTonalIconBadge(
                            icon = Icons.AutoMirrored.Outlined.EventNote,
                            tint = Color(0xFF7C3AED),
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Assignment Due Reminders",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "From cached deadlines · 0 background requests",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.assignmentRemindersEnabled,
                            onCheckedChange = viewModel::setAssignmentRemindersEnabled,
                        )
                    }

                    AnimatedVisibility(visible = settings.assignmentRemindersEnabled) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Remind before deadline",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                SettingsSegmentedPillRow(
                                    options = listOf(6 to "6h", 24 to "24h", 48 to "48h"),
                                    selected = settings.assignmentReminderHoursBefore,
                                    onSelect = viewModel::setAssignmentReminderHoursBefore,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (customIntervalTarget != null) {
        val dialogTitle = when (customIntervalTarget) {
            "forums" -> "Custom Forum Interval"
            "grades" -> "Custom Grade Check Interval"
            else -> "Custom Announcement Interval"
        }
        val dialogInitialMinutes = when (customIntervalTarget) {
            "forums" -> settings.forumCheckIntervalMinutes
            "grades" -> settings.gradeCheckIntervalMinutes
            else -> settings.announcementCheckIntervalMinutes
        }
        CustomIntervalDialog(
            title = dialogTitle,
            initialMinutes = dialogInitialMinutes,
            onConfirm = { totalMinutes ->
                when (customIntervalTarget) {
                    "forums" -> viewModel.setForumCheckIntervalMinutes(totalMinutes)
                    "grades" -> viewModel.setGradeCheckIntervalMinutes(totalMinutes)
                    else -> viewModel.setAnnouncementCheckIntervalMinutes(totalMinutes)
                }
                customIntervalTarget = null
            },
            onDismiss = { customIntervalTarget = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotificationChannelCard(
    position: ExpressiveRowPosition,
    icon: ImageVector,
    iconTint: Color,
    title: String,
    summary: String,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    currentMinutes: Long,
    onSelectMinutes: (Long) -> Unit,
    onOpenCustom: () -> Unit,
    scope: AnnouncementNotificationScope? = null,
    onSelectScope: ((AnnouncementNotificationScope) -> Unit)? = null,
    onPickCourses: (() -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null,
) {
    val presets = listOf(15L to "15m", 30L to "30m", 60L to "1h", 180L to "3h")
    val isCustom = presets.none { it.first == currentMinutes }

    ExpressiveRowCard(position = position) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsTonalIconBadge(icon = icon, tint = iconTint)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                )
            }

            AnimatedVisibility(visible = enabled) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Check every",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                presets.forEach { (mins, label) ->
                                    SettingsChoicePill(
                                        label = label,
                                        selected = currentMinutes == mins,
                                        onClick = { onSelectMinutes(mins) },
                                    )
                                }
                                SettingsChoicePill(
                                    label = "Custom",
                                    selected = isCustom,
                                    onClick = onOpenCustom,
                                )
                            }
                        }

                        if (scope != null && onSelectScope != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Courses to monitor",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (onPickCourses != null) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        SettingsChoicePill("Starred", scope == AnnouncementNotificationScope.STARRED) {
                                            onSelectScope(AnnouncementNotificationScope.STARRED)
                                        }
                                        SettingsChoicePill("In Progress", scope == AnnouncementNotificationScope.IN_PROGRESS) {
                                            onSelectScope(AnnouncementNotificationScope.IN_PROGRESS)
                                        }
                                        SettingsChoicePill("Selected courses", scope == AnnouncementNotificationScope.SELECTED, onPickCourses)
                                    }
                                    if (scope == AnnouncementNotificationScope.SELECTED) {
                                        androidx.compose.material3.TextButton(onClick = onPickCourses) {
                                            Text("Manage selected courses")
                                        }
                                    }
                                } else SettingsSegmentedPillRow(
                                    options = listOf(
                                        AnnouncementNotificationScope.STARRED to "Starred",
                                        AnnouncementNotificationScope.IN_PROGRESS to "In Progress",
                                    ),
                                    selected = scope,
                                    onSelect = onSelectScope,
                                )
                            }
                        }
                    }
                }
            }
            extra?.invoke()
        }
    }
}

// ============================================================================
// Category 3: Courses & Playback
// ============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudySettingsSection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    val settings = uiState.settings

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Courses Stack
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsSectionHeader(title = "Courses")

            ExpressiveRowCard(position = ExpressiveRowPosition.FIRST) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Default Course View",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    SettingsSegmentedPillRow(
                        options = listOf(
                            CourseClassification.FAVOURITES to "Starred",
                            CourseClassification.IN_PROGRESS to "In Progress",
                            CourseClassification.ALL to "All",
                        ),
                        selected = settings.defaultCourseFilter,
                        onSelect = viewModel::setDefaultCourseFilter,
                    )
                }
            }

            SettingsSwitchRow(
                title = "Continue Watching Shelf",
                subtitle = "Show unfinished lectures at the top of Courses",
                icon = Icons.Outlined.VideoLibrary,
                checked = settings.showContinueWatching,
                onCheckedChange = viewModel::setShowContinueWatching,
                position = ExpressiveRowPosition.LAST,
            )
        }

        // Video Player Stack
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsSectionHeader(title = "Video Player")

            ExpressiveRowCard(position = ExpressiveRowPosition.FIRST) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SettingsNeutralIconBadge(icon = Icons.Outlined.Speed)
                            Text(
                                text = "Default Playback Speed",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        SettingsStatusPill(
                            text = SettingsRules.formatPlaybackSpeed(settings.defaultPlaybackSpeed),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SettingsRules.PLAYBACK_SPEED_PRESETS.forEach { preset ->
                            SettingsChoicePill(
                                label = SettingsRules.formatPlaybackSpeed(preset),
                                selected = abs(settings.defaultPlaybackSpeed - preset) < 0.01f,
                                onClick = { viewModel.setDefaultSpeed(preset) },
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Slider(
                            value = settings.defaultPlaybackSpeed,
                            onValueChange = { raw ->
                                val stepped = ((raw * 4f).roundToInt() / 4f).coerceIn(0.5f, 3.0f)
                                viewModel.setDefaultSpeed(stepped)
                            },
                            valueRange = 0.5f..3.0f,
                            steps = 9,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            listOf("0.5×", "1.0×", "1.5×", "2.0×", "3.0×").forEach { tick ->
                                Text(
                                    text = tick,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            SettingsSwitchRow(
                title = "Captions On by Default",
                subtitle = "Automatically show Hebrew / WebVTT subtitles",
                icon = Icons.Outlined.ClosedCaption,
                checked = settings.captionsDefault,
                onCheckedChange = viewModel::setCaptionsDefault,
                position = ExpressiveRowPosition.MIDDLE,
            )

            SettingsSwitchRow(
                title = "Hide speaker names",
                subtitle = "Hide repeated names at the start of captions",
                icon = Icons.Outlined.ClosedCaption,
                checked = settings.hideSpeakerNames,
                onCheckedChange = viewModel::setHideSpeakerNames,
                position = ExpressiveRowPosition.LAST,
            )
        }
    }
}

// ============================================================================
// Category 4: Storage & Diagnostics
// ============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StorageSettingsSection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    onOpenStorageManager: () -> Unit,
    onOpenApiErrorLogs: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val okBg = if (isDark) Color(0xFF1A3A26) else Color(0xFFE6F4EA)
    val okFg = if (isDark) Color(0xFF81C995) else Color(0xFF1B7B34)
    val filesColor = Color(0xFF0D9488)
    val cacheColor = Color(0xFF7C3AED)

    val bar = remember(uiState.totalVideoBytes, uiState.totalFileBytes, uiState.totalCacheBytes) {
        SettingsRules.computeStorageBarFractions(
            videoBytes = uiState.totalVideoBytes,
            fileBytes = uiState.totalFileBytes,
            cacheBytes = uiState.totalCacheBytes,
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Real-data Storage Breakdown Card
        ExpressiveRowCard(position = ExpressiveRowPosition.SINGLE) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Offline Storage Used",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatStorageBytes(uiState.grandTotalStorageBytes),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onOpenStorageManager),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Manage",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                // Multi-segment bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    if (bar.hasAnyData) {
                        Row(
                            modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (bar.videoFraction > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(bar.videoFraction.coerceAtLeast(0.02f))
                                        .fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                            }
                            if (bar.fileFraction > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(bar.fileFraction.coerceAtLeast(0.02f))
                                        .fillMaxHeight()
                                        .background(filesColor),
                                )
                            }
                            if (bar.cacheFraction > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(bar.cacheFraction.coerceAtLeast(0.02f))
                                        .fillMaxHeight()
                                        .background(cacheColor),
                                )
                            }
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StorageLegendItem(
                        color = MaterialTheme.colorScheme.primary,
                        label = "Videos · ${formatStorageBytes(uiState.totalVideoBytes)}",
                    )
                    StorageLegendItem(
                        color = filesColor,
                        label = "Course Files · ${formatStorageBytes(uiState.totalFileBytes)}",
                    )
                    StorageLegendItem(
                        color = cacheColor,
                        label = "Cache · ${formatStorageBytes(uiState.totalCacheBytes)}",
                    )
                }
            }
        }

        com.betterbgu.app.feature.updates.UpdateSettings()

        // Downloads & Diagnostics Stack
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsSectionHeader(title = "Downloads & Diagnostics")

            SettingsSwitchRow(
                title = "Wi-Fi Only Downloads",
                subtitle = "Ask before downloading lectures over mobile data",
                icon = Icons.Outlined.Wifi,
                checked = uiState.settings.wifiOnlyDownloads,
                onCheckedChange = viewModel::setWifiOnlyDownloads,
                position = ExpressiveRowPosition.FIRST,
            )

            ExpressiveRowCard(position = ExpressiveRowPosition.MIDDLE) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SettingsNeutralIconBadge(icon = Icons.Outlined.Folder)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Export Location",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = when (uiState.settings.exportFolderMode) {
                                    ExportFolderMode.APP_FOLDER -> "Downloads/BetterBGU · Movies/BetterBGU"
                                    ExportFolderMode.DIRECT -> "Directly in Downloads · Movies"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    SettingsSegmentedPillRow(
                        options = listOf(
                            ExportFolderMode.APP_FOLDER to "BetterBGU folder",
                            ExportFolderMode.DIRECT to "Downloads",
                        ),
                        selected = uiState.settings.exportFolderMode,
                        onSelect = viewModel::setExportFolderMode,
                    )
                }
            }

            ExpressiveRowCard(
                position = ExpressiveRowPosition.LAST,
                onClick = onOpenApiErrorLogs,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SettingsNeutralIconBadge(icon = Icons.Outlined.BugReport)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Error Logs",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Inspect sanitized Moodle, Gezer & playback errors",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SettingsStatusPill(
                        text = if (uiState.apiErrorCount == 0) {
                            "0 errors"
                        } else {
                            "${uiState.apiErrorCount} ${if (uiState.apiErrorCount == 1) "error" else "errors"}"
                        },
                        containerColor = if (uiState.apiErrorCount == 0) okBg else MaterialTheme.colorScheme.errorContainer,
                        contentColor = if (uiState.apiErrorCount == 0) okFg else MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StorageLegendItem(
    color: Color,
    label: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ============================================================================
// Category 5: Account & Security
// ============================================================================

@Composable
internal fun AccountSettingsSection(
    uiState: SettingsUiState,
    onSelectBguCampus: (BguCampus?) -> Unit,
    onOpenUpdateId: () -> Unit,
    onOpenClearId: () -> Unit,
    onOpenUpdatePassword: () -> Unit,
    onOpenSignOut: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val connectedBg = if (isDark) Color(0xFF1A3A26) else Color(0xFFE6F4EA)
    val connectedFg = if (isDark) Color(0xFF81C995) else Color(0xFF1B7B34)
    val monogram = remember(uiState.username) { SettingsRules.deriveMonogram(uiState.username) }
    val actionsEnabled = !uiState.isSigningOut && !uiState.isUpdatingPassword && !uiState.isUpdatingGezerId

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Identity Card
        ExpressiveRowCard(position = ExpressiveRowPosition.SINGLE) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = monogram,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = uiState.username?.takeIf { it.isNotBlank() } ?: "Signed in",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "BGU Moodle · Encrypted on-device via Android Keystore",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Academic Campus (Auto-detected from BGU4U or manual override)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsSectionHeader(title = "BGU Campus")

            ExpressiveRowCard(position = ExpressiveRowPosition.SINGLE) {
                val detectedCampus = uiState.settings.detectedBguCampus
                val campusOverride = uiState.settings.bguCampusOverride
                val effectiveCampusLabel = when (uiState.settings.effectiveBguCampus) {
                    BguCampus.EILAT -> "Eilat"
                    BguCampus.BEER_SHEVA -> "Beer-Sheva"
                }
                val campusSubtitle = when {
                    campusOverride != null -> "Manual selection · used for BGU4U grade distributions & course search"
                    detectedCampus != null -> "Auto-detected from BGU4U ($effectiveCampusLabel)"
                    else -> "Auto-detected from BGU4U on sync · currently Beer-Sheva"
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SettingsNeutralIconBadge(icon = Icons.Outlined.School)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Campus",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = campusSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    SettingsSegmentedPillRow(
                        options = listOf(
                            null to "Auto",
                            BguCampus.BEER_SHEVA to "Beer-Sheva",
                            BguCampus.EILAT to "Eilat",
                        ),
                        selected = campusOverride,
                        onSelect = onSelectBguCampus,
                    )
                }
            }
        }

        // Credentials Stack
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsSectionHeader(title = "Credentials")

            // Government ID (Gezer Exams)
            ExpressiveRowCard(position = ExpressiveRowPosition.FIRST) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SettingsNeutralIconBadge(icon = Icons.Outlined.Badge)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "ID",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                SettingsStatusPill(
                                    text = if (uiState.hasGezerId) "Connected" else "Not set",
                                    containerColor = if (uiState.hasGezerId) connectedBg else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = if (uiState.hasGezerId) connectedFg else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = "Used for Gezer exam grades & scanned PDFs",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (uiState.hasGezerId) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(enabled = actionsEnabled, onClick = onOpenClearId),
                            ) {
                                Text(
                                    text = "Clear",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(enabled = actionsEnabled, onClick = onOpenUpdateId),
                        ) {
                            Text(
                                text = if (uiState.hasGezerId) "Update" else "Set",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            // Password Row
            ExpressiveRowCard(position = ExpressiveRowPosition.LAST) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SettingsNeutralIconBadge(icon = Icons.Outlined.Lock)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Password",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Re-verify without losing offline videos or files",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = actionsEnabled, onClick = onOpenUpdatePassword),
                    ) {
                        Text(
                            text = "Update",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        // Sign Out Destructive Card
        Surface(
            shape = expressiveRowShape(ExpressiveRowPosition.SINGLE),
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.28f)),
            modifier = Modifier
                .fillMaxWidth()
                .clip(expressiveRowShape(ExpressiveRowPosition.SINGLE))
                .clickable(enabled = actionsEnabled, onClick = onOpenSignOut),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Logout,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (uiState.isSigningOut) "Signing out..." else "Sign Out",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
