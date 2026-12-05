package com.rovia.music.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.rovia.music.R
import com.rovia.music.data.mediastore.LocalAudioTrack

/** Dismiss handle for the open player menu. */
val LocalPlayerMenuDismiss = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * One row of the player menu: a segmented card row on surfaceContainerHigh
 * that dismisses the menu after its action.
 */
@Composable
fun ColumnScope.PlayerMenuItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val dismiss = LocalPlayerMenuDismiss.current
    val colorScheme = MaterialTheme.colorScheme

    DropdownMenuItem(
        text = {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        onClick = {
            onClick()
            dismiss?.invoke()
        },
        modifier = modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(colorScheme.surfaceContainerHigh),
        leadingIcon = leadingIcon,
        enabled = enabled,
        colors = MenuDefaults.itemColors(
            textColor = colorScheme.onSurface,
            leadingIconColor = colorScheme.onSurface,
            trailingIconColor = colorScheme.onSurface,
            disabledTextColor = colorScheme.onSurfaceVariant,
            disabledLeadingIconColor = colorScheme.onSurfaceVariant,
            disabledTrailingIconColor = colorScheme.onSurfaceVariant,
        ),
    )
}

/**
 * The three-dot menu of the full player screen.
 *
 * It starts with the same three actions as the shared track menu: song
 * info, add to liked songs, add to playlist, and a sleep timer. It lives
 * in its own file
 * on purpose: player-only features belong here, so they never change the
 * shared track menu used by the track lists.
 *
 * Extra player actions go through [menuContent], which receives a dismiss
 * handle for the menu.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlayerMenu(
    onTrackInfoClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    track: LocalAudioTrack? = null,
    isLiked: Boolean = false,
    onToggleLike: ((LocalAudioTrack) -> Unit)? = null,
    onAddToPlaylist: ((LocalAudioTrack) -> Unit)? = null,
    onSleepTimerClick: (() -> Unit)? = null,
    menuContent: @Composable ColumnScope.(dismissMenu: () -> Unit) -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    val dismiss = { expanded = false }

    Box(modifier = modifier) {
        FilledIconButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.size(40.dp),
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContentColor = MaterialTheme.colorScheme.outline,
            ),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_more_vert),
                contentDescription = stringResource(R.string.track_menu_open),
                modifier = Modifier.size(24.dp),
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = Color.Transparent,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            CompositionLocalProvider(LocalPlayerMenuDismiss provides dismiss) {
                Column(
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    PlayerMenuItem(
                        text = stringResource(R.string.track_info_open),
                        leadingIcon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_info),
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                        enabled = enabled,
                        onClick = onTrackInfoClick,
                    )

                    if (track != null && onToggleLike != null) {
                        PlayerMenuItem(
                            text = stringResource(
                                if (isLiked) R.string.like_remove else R.string.like_add
                            ),
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(
                                        if (isLiked) {
                                            R.drawable.ic_favorite
                                        } else {
                                            R.drawable.ic_favorite_border
                                        }
                                    ),
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            enabled = enabled,
                            onClick = { onToggleLike(track) },
                        )
                    }

                    if (track != null && onAddToPlaylist != null) {
                        PlayerMenuItem(
                            text = stringResource(R.string.playlist_add_to),
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_add),
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            enabled = enabled,
                            onClick = { onAddToPlaylist(track) },
                        )
                    }

                    if (track != null && onSleepTimerClick != null) {
                        PlayerMenuItem(
                            text = stringResource(R.string.sleep_timer_menu),
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_bedtime),
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            enabled = enabled,
                            onClick = onSleepTimerClick,
                        )
                    }

                    menuContent(dismiss)
                }
            }
        }
    }
}
