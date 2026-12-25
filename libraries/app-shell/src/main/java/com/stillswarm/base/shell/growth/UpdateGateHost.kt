package com.stillswarm.base.shell.growth

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stillswarm.base.growth.PlayStoreListingOpener
import com.stillswarm.base.growth.StoreListingOpener
import com.stillswarm.base.growth.UpdateGateSession
import com.stillswarm.base.growth.UpdateRequirement
import com.stillswarm.base.shell.R
import com.stillswarm.base.ui.StillswarmBaseTheme
import com.stillswarm.base.ui.components.AppDialog
import kotlinx.coroutines.launch

/**
 * Observes [UpdateGateSession.state] and displays a blocking Force Update modal or snoozeable
 * Soft Update dialog styled with [StillswarmBaseTheme].
 */
@Composable
fun UpdateGateHost(
    session: UpdateGateSession,
    storeListingOpener: StoreListingOpener = PlayStoreListingOpener(),
) {
    val state by session.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    UpdateGateDialog(
        requirement = state.requirement,
        onUpdateClick = { storeListingOpener.openStoreListing(context) },
        onSnoozeClick = { scope.launch { session.snoozeSoftUpdate() } },
    )
}

@Composable
internal fun UpdateGateDialog(
    requirement: UpdateRequirement,
    onUpdateClick: () -> Unit,
    onSnoozeClick: () -> Unit,
) {
    when (requirement) {
        UpdateRequirement.UpToDate -> Unit
        is UpdateRequirement.ForceRequired -> {
            StillswarmBaseTheme {
                AppDialog(
                    title = stringResource(R.string.stillswarm_update_force_title),
                    confirmText = stringResource(R.string.stillswarm_update_action),
                    onConfirm = onUpdateClick,
                    onDismissRequest = {},
                    dismissText = null,
                    properties = DialogProperties(
                        dismissOnBackPress = false,
                        dismissOnClickOutside = false,
                    ),
                    content = {
                        Text(
                            text = stringResource(
                                R.string.stillswarm_update_force_message,
                                requirement.targetVersion.toString(),
                            ),
                        )
                    },
                )
            }
        }
        is UpdateRequirement.SoftRecommended -> {
            StillswarmBaseTheme {
                AppDialog(
                    title = stringResource(R.string.stillswarm_update_soft_title),
                    confirmText = stringResource(R.string.stillswarm_update_action),
                    onConfirm = onUpdateClick,
                    onDismissRequest = onSnoozeClick,
                    dismissText = stringResource(R.string.stillswarm_update_not_now),
                    content = {
                        Text(
                            text = stringResource(
                                R.string.stillswarm_update_soft_message,
                                requirement.targetVersion.toString(),
                            ),
                        )
                    },
                )
            }
        }
    }
}
