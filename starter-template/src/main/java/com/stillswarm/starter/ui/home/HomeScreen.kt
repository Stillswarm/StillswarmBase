package com.stillswarm.starter.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stillswarm.base.shell.StillswarmAppShell
import com.stillswarm.base.ui.Dimens
import com.stillswarm.base.ui.components.AppMenuItem
import com.stillswarm.base.ui.components.AppTopBar
import com.stillswarm.base.ui.components.AppTopBarAction
import com.stillswarm.base.ui.components.HLCard
import com.stillswarm.base.ui.components.SuperButton
import com.stillswarm.base.ui.components.VLCard
import com.stillswarm.starter.R

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    modifier: Modifier = Modifier,
    bottomBar: @Composable () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HomeScreenContent(
        state = state,
        onOpenPremium = viewModel::openPremium,
        onOpenSettings = viewModel::openSettings,
        onOpenAbout = viewModel::openAbout,
        modifier = modifier,
        bottomBar = bottomBar,
    )
}

@Composable
fun HomeScreenContent(
    state: HomeUiState,
    onOpenPremium: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
    bottomBar: @Composable () -> Unit = {},
) {
    val appName = stringResource(R.string.app_name)
    val headline = state.remoteHeadline.ifBlank { stringResource(R.string.home_headline_default) }

    StillswarmAppShell(
        bottomBar = bottomBar,
        topBar = {
            AppTopBar(
                title = appName,
                action = AppTopBarAction.Overflow(
                    contentDescription = stringResource(R.string.action_more_options),
                    items = listOf(
                        AppMenuItem(
                            text = stringResource(R.string.action_open_settings),
                            onClick = onOpenSettings,
                        ),
                        AppMenuItem(
                            text = stringResource(R.string.action_open_about),
                            onClick = onOpenAbout,
                        ),
                    ),
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = null,
                        )
                    },
                ),
            )
        },
        content = { padding ->
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(Dimens.medium),
                verticalArrangement = Arrangement.spacedBy(Dimens.medium),
                content = {
                    VLCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onOpenSettings,
                        content = {
                            Text(
                                text = headline,
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Text(
                                text = stringResource(R.string.home_subtitle),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(R.string.home_limit_summary, state.freeDailyLimit),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        },
                    )
                    if (state.showPremiumBanner || state.hasLifetimeAccess) {
                        HLCard(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onOpenPremium,
                            content = {
                                Text(
                                    text = stringResource(
                                        if (state.hasLifetimeAccess) R.string.home_premium_card_title_owned
                                        else R.string.home_premium_card_title_free,
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = stringResource(
                                        if (state.hasLifetimeAccess) R.string.home_premium_card_summary_owned
                                        else R.string.home_premium_card_summary_free,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                    }
                    SuperButton(
                        text = stringResource(
                            if (state.hasLifetimeAccess) R.string.action_manage_premium
                            else R.string.action_upgrade,
                        ),
                        onClick = onOpenPremium,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
            )
        },
    )
}
