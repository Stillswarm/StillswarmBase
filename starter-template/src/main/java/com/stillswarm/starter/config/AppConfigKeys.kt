package com.stillswarm.starter.config

import com.stillswarm.base.config.ConfigKey
import com.stillswarm.base.growth.ReviewConfigKeys
import com.stillswarm.base.growth.UpdateConfigKeys

object AppConfigKeys {
    val welcomeHeadline = ConfigKey.string(
        name = "welcome_headline",
        defaultValue = "",
        validate = { it.length <= 80 },
    )
    val premiumBannerEnabled = ConfigKey.boolean(
        name = "premium_banner_enabled",
        defaultValue = true,
    )
    val freeDailyLimit = ConfigKey.int(
        name = "free_daily_limit",
        defaultValue = 5,
        validate = { it in 1..100 },
    )

    val all: List<ConfigKey<*>> =
        listOf(welcomeHeadline, premiumBannerEnabled, freeDailyLimit) +
            UpdateConfigKeys.all +
            ReviewConfigKeys.all
}
