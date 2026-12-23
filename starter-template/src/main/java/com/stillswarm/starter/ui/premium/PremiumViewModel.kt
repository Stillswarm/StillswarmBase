package com.stillswarm.starter.ui.premium

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stillswarm.base.billing.BillingState
import com.stillswarm.base.navigation.Navigator
import com.stillswarm.base.play.billing.PlayBilling
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class PremiumViewModel(
    private val playBilling: PlayBilling?,
    val productId: String,
    val setupError: String?,
    private val navigator: Navigator,
) : ViewModel() {
    private val fallbackState = MutableStateFlow(BillingState())
    val billingState: StateFlow<BillingState> = playBilling?.state ?: fallbackState.asStateFlow()
    val isConfigured: Boolean = playBilling != null && productId.isNotBlank()

    fun refresh() {
        val activeBilling = playBilling ?: return
        viewModelScope.launch { activeBilling.refresh() }
    }

    fun purchase(activity: Activity) {
        val activeBilling = playBilling ?: return
        if (productId.isBlank()) return
        viewModelScope.launch {
            activeBilling.purchase(activity, productId)
        }
    }

    fun back() = navigator.back()
}
