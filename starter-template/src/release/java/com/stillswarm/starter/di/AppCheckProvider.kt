package com.stillswarm.starter.di

import com.stillswarm.base.firebase.appcheck.FirebaseAppCheckTokenProvider

internal fun installAppCheckProvider() {
    FirebaseAppCheckTokenProvider.installPlayIntegrity()
}
