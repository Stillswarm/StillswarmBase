package com.stillswarm.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generateFoundationStartupProfile() {
        baselineProfileRule.collect(
            packageName = "com.example.stillswarmbase",
            includeInStartupProfile = true,
            profileBlock = {
                pressHome()
                startActivityAndWait()
                device.wait(Until.hasObject(By.pkg("com.example.stillswarmbase")), 5_000)
            },
        )
    }
}
