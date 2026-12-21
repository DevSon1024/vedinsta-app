package com.devson.vedinsta.ui.screen.setting

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Centralized Google Apps / Play Store style Material 3 Expressive surface hierarchy tokens.
 */
@Immutable
data class SettingsSurfaceTokens(
    val pageBackground: Color,
    val cardContainer: Color,
    val nestedContainer: Color,
    val scrolledTopBar: Color
)

@Composable
fun rememberSettingsSurfaceTokens(): SettingsSurfaceTokens {
    val colorScheme = MaterialTheme.colorScheme
    return remember(colorScheme) {
        val isLight = colorScheme.surface.luminance() > 0.5f
        val isAmoled = !isLight && colorScheme.background == Color.Black
        when {
            isLight -> SettingsSurfaceTokens(
                pageBackground = colorScheme.surfaceContainer,
                cardContainer = colorScheme.surfaceContainerLowest,
                nestedContainer = colorScheme.surfaceContainer,
                scrolledTopBar = colorScheme.surfaceContainerHigh
            )
            isAmoled -> SettingsSurfaceTokens(
                pageBackground = Color.Black,
                cardContainer = colorScheme.surfaceContainerLow,
                nestedContainer = colorScheme.surfaceContainer,
                scrolledTopBar = Color.Black
            )
            else -> SettingsSurfaceTokens(
                pageBackground = colorScheme.surface,
                cardContainer = colorScheme.surfaceContainerHigh,
                nestedContainer = colorScheme.surfaceContainerHighest,
                scrolledTopBar = colorScheme.surfaceContainer
            )
        }
    }
}

/**
 * Computes the Material 3 Expressive segmented corner shape for an item at [index] in a group of [count].
 */
fun expressiveItemShape(index: Int, count: Int): RoundedCornerShape {
    return when {
        count <= 1 -> RoundedCornerShape(24.dp)
        index == 0 -> RoundedCornerShape(
            topStart = 24.dp,
            topEnd = 24.dp,
            bottomStart = 4.dp,
            bottomEnd = 4.dp
        )
        index == count - 1 -> RoundedCornerShape(
            topStart = 4.dp,
            topEnd = 4.dp,
            bottomStart = 24.dp,
            bottomEnd = 24.dp
        )
        else -> RoundedCornerShape(4.dp)
    }
}

class ExpressiveGroupScope {
    internal val items = mutableListOf<@Composable (Shape) -> Unit>()

    fun item(content: @Composable (shape: Shape) -> Unit) {
        items.add(content)
    }
}

/**
 * Material 3 Expressive settings scaffold with [LargeTopAppBar] and collapsing scroll behavior.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpressiveSettingsScaffold(
    title: String,
    showBackButton: Boolean = true,
    onBackClick: () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    val tokens = rememberSettingsSurfaceTokens()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = {
                    Text(
                        text = title,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBackClick) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    }
                },
                actions = actions,
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = tokens.pageBackground,
                    scrolledContainerColor = tokens.scrolledTopBar
                )
            )
        },
        containerColor = tokens.pageBackground,
        contentWindowInsets = WindowInsets.systemBars,
        content = content
    )
}

/**
 * Reusable Material 3 Expressive card with 24.dp corners and unified [SettingsSurfaceTokens.cardContainer].
 */
@Composable
fun ExpressiveSettingsCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    containerColor: Color = rememberSettingsSurfaceTokens().cardContainer,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = containerColor
    ) {
        Column(content = content)
    }
}

/**
 * Material 3 Expressive grouped settings container with segmented rounded corners and 2.dp spacing.
 */
@Composable
fun ExpressiveSettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: ExpressiveGroupScope.() -> Unit
) {
    val scope = ExpressiveGroupScope().apply(content)
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 8.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val count = scope.items.size
            scope.items.forEachIndexed { index, itemContent ->
                itemContent(expressiveItemShape(index, count))
            }
        }
    }
}

/**
 * Material 3 Expressive settings row with a 40.dp tinted icon container, bold title, muted subtitle,
 * optional badge, and trailing chevron or custom content.
 */
@Composable
fun ExpressiveSettingsRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    shape: Shape = RoundedCornerShape(24.dp),
    iconContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    iconColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    badgeText: String? = null,
    badgeContainerColor: Color = rememberSettingsSurfaceTokens().nestedContainer,
    badgeContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    enabled: Boolean = true,
    showChevron: Boolean = true,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    trailingContent: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val tokens = rememberSettingsSurfaceTokens()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.52f)
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(enabled = enabled, onClick = onClick)
                } else {
                    Modifier
                }
            ),
        shape = shape,
        color = tokens.cardContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(iconContainerColor, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor
                    )
                }
            }

            if (!badgeText.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = badgeContainerColor
                ) {
                    Text(
                        text = badgeText,
                        color = badgeContentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            if (trailingContent != null) {
                Spacer(modifier = Modifier.width(8.dp))
                trailingContent()
            } else if (showChevron) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * Material 3 Expressive toggle row wrapping [ExpressiveSettingsRow] with a [Switch].
 */
@Composable
fun ExpressiveSwitchRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shape: Shape = RoundedCornerShape(24.dp),
    iconContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    iconColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    enabled: Boolean = true,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    ExpressiveSettingsRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        shape = shape,
        iconContainerColor = iconContainerColor,
        iconColor = iconColor,
        enabled = enabled,
        showChevron = false,
        subtitleColor = subtitleColor,
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled
            )
        },
        onClick = { onCheckedChange(!checked) }
    )
}

data class ExpressiveDialogOption<T>(
    val title: String,
    val description: String,
    val value: T
)

/**
 * Reusable Material 3 Expressive single-choice selection dialog.
 */
@Composable
fun <T> ExpressiveSingleChoiceDialog(
    title: String,
    options: List<ExpressiveDialogOption<T>>,
    selectedValue: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = rememberSettingsSurfaceTokens()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option ->
                    val isSelected = option.value == selectedValue
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                },
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable { onSelect(option.value) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        } else {
                            tokens.nestedContainer
                        }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = null
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = option.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = option.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", fontWeight = FontWeight.Bold)
            }
        },
        containerColor = tokens.cardContainer,
        shape = RoundedCornerShape(24.dp)
    )
}
