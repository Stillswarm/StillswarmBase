package com.stillswarm.starter.ui.premium

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stillswarm.base.billing.BillingState
import com.stillswarm.base.billing.CheckoutState
import com.stillswarm.base.shell.StillswarmAppShell
import com.stillswarm.base.ui.Dimens
import com.stillswarm.base.ui.StillswarmBaseTheme
import com.stillswarm.base.ui.components.AppBarIcon
import com.stillswarm.base.ui.components.AppTopBar
import com.stillswarm.base.ui.components.ButtonState
import com.stillswarm.base.ui.components.InlineButton
import com.stillswarm.base.ui.components.SuperButton
import com.stillswarm.starter.R

@Composable
fun PremiumScreen(
    viewModel: PremiumViewModel,
    modifier: Modifier = Modifier,
    bottomBar: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val state by viewModel.billingState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        if (viewModel.isConfigured) {
            viewModel.refresh()
        }
    }

    StillswarmBaseTheme {
        StillswarmAppShell(
            bottomBar = bottomBar,
            topBar = {
                AppTopBar(
                    title = stringResource(R.string.premium_title),
                    navigation = AppBarIcon(
                        contentDescription = stringResource(R.string.action_back),
                        onClick = viewModel::back,
                        icon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = null,
                            )
                        },
                    ),
                )
            },
            content = { insets ->
                Column(
                    modifier = modifier
                        .fillMaxSize()
                        .padding(insets)
                        .verticalScroll(rememberScrollState())
                        .padding(Dimens.medium),
                    verticalArrangement = Arrangement.spacedBy(Dimens.medium),
                    content = {
                        Text(
                            text = stringResource(R.string.premium_title),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            text = stringResource(R.string.premium_description),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!viewModel.isConfigured) {
                            UnconfiguredPremiumContent(setupError = viewModel.setupError)
                        } else {
                            ConfiguredPremiumContent(
                                state = state,
                                productId = viewModel.productId,
                                onPurchase = { context.findActivity()?.let(viewModel::purchase) },
                                onRestore = viewModel::refresh,
                            )
                        }
                    },
                )
            },
        )
    }
}

@Composable
private fun UnconfiguredPremiumContent(setupError: String?) {
    Text(
        text = setupError ?: stringResource(R.string.premium_unconfigured_default),
    )
    Text(
        text = stringResource(R.string.premium_unconfigured_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ConfiguredPremiumContent(
    state: BillingState,
    productId: String,
    onPurchase: () -> Unit,
    onRestore: () -> Unit,
) {
    val owned = productId in state.ownedProductIds
    val pending = productId in state.pendingProductIds
    val busy = state.isCheckoutBusy()
    val product = state.products.firstOrNull { it.id == productId } ?: state.products.singleOrNull()

    Text(
        text = stringResource(premiumStatusRes(owned = owned, pending = pending)),
        style = MaterialTheme.typography.titleMedium,
    )
    checkoutHintRes(state.checkout)?.let { hintRes ->
        Text(text = stringResource(hintRes))
    }
    state.error?.let { errorText ->
        Text(
            text = errorText,
            color = MaterialTheme.colorScheme.error,
        )
    }
    val priceLabel = product?.formattedPrice ?: stringResource(R.string.premium_unlock_unavailable)
    val unlockText = if (owned) {
        stringResource(R.string.premium_unlocked_button)
    } else {
        stringResource(R.string.premium_unlock_button, priceLabel)
    }
    SuperButton(
        text = unlockText,
        onClick = onPurchase,
        modifier = Modifier.fillMaxWidth(),
        state = resolveUnlockButtonState(
            busy = busy,
            canPurchase = !owned && !pending && product != null,
        ),
    )
    InlineButton(
        text = stringResource(R.string.action_restore_purchases),
        onClick = onRestore,
        state = if (busy) ButtonState.Loading else ButtonState.Enabled,
    )
    if (product == null && !state.loading) {
        Text(
            text = stringResource(R.string.premium_product_unavailable),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun BillingState.isCheckoutBusy(): Boolean =
    loading || checkout == CheckoutState.Preparing || checkout == CheckoutState.AwaitingResult

private fun premiumStatusRes(owned: Boolean, pending: Boolean): Int =
    when {
        owned -> R.string.premium_status_owned
        pending -> R.string.premium_status_pending
        else -> R.string.premium_status_locked
    }

private fun checkoutHintRes(checkout: CheckoutState): Int? =
    when (checkout) {
        CheckoutState.Preparing -> R.string.premium_checkout_preparing
        CheckoutState.AwaitingResult -> R.string.premium_checkout_awaiting
        else -> null
    }

private fun resolveUnlockButtonState(busy: Boolean, canPurchase: Boolean): ButtonState =
    when {
        busy -> ButtonState.Loading
        canPurchase -> ButtonState.Enabled
        else -> ButtonState.Disabled
    }

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
