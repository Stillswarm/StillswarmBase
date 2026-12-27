package com.stillswarm.base.growth

import com.stillswarm.base.config.ConfigSession
import com.stillswarm.base.config.RemoteConfigSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateGateSessionTest {
    private val oneDayMs = 24L * 60L * 60L * 1_000L

    @Test
    fun defaultsStayUpToDateAndMarkConfigLoaded() = runTest {
        val storage = TestPreferenceStore()
        val config = ConfigSession(
            keys = UpdateConfigKeys.all,
            storage = storage,
            namespace = "test_defaults",
        )
        config.start()
        val gate = UpdateGateSession(
            installedVersionName = "1.0.0",
            configSession = config,
            storage = storage,
            namespace = "test_defaults",
        )
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { gate.start() }

        assertTrue(gate.state.value.configLoaded)
        assertTrue(gate.state.value.remoteConfigSettled)
        assertEquals(UpdateRequirement.UpToDate, gate.state.value.requirement)
        job.cancel()
    }

    @Test
    fun malformedInstalledVersionFailsOpen() = runTest {
        val storage = TestPreferenceStore()
        val config = ConfigSession(
            keys = UpdateConfigKeys.all,
            storage = storage,
            namespace = "test_malformed",
        )
        config.start()
        config.setOverride(UpdateConfigKeys.minSupportedVersion, "9.9.9")
        val gate = UpdateGateSession(
            installedVersionName = "nightly-snapshot",
            configSession = config,
            storage = storage,
            namespace = "test_malformed",
        )
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { gate.start() }

        assertEquals(UpdateRequirement.UpToDate, gate.state.value.requirement)
        job.cancel()
    }

    @Test
    fun forceUpdateOverridesSoftUpdateAndIgnoresSnooze() = runTest {
        val storage = TestPreferenceStore()
        val config = ConfigSession(
            keys = UpdateConfigKeys.all,
            storage = storage,
            namespace = "test_force",
        )
        config.start()
        config.setOverride(UpdateConfigKeys.recommendedVersion, "1.5.0")
        val gate = UpdateGateSession(
            installedVersionName = "1.2.0",
            configSession = config,
            storage = storage,
            namespace = "test_force",
        )
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { gate.start() }

        assertTrue(gate.state.value.requirement is UpdateRequirement.SoftRecommended)
        gate.snoozeSoftUpdate()
        assertEquals(UpdateRequirement.UpToDate, gate.state.value.requirement)

        config.setOverride(UpdateConfigKeys.minSupportedVersion, "1.3.0")

        assertEquals(
            UpdateRequirement.ForceRequired(
                installedVersion = SemVer(
                    major = 1,
                    minor = 2,
                    patch = 0,
                ),
                targetVersion = SemVer(
                    major = 1,
                    minor = 5,
                    patch = 0,
                ),
            ),
            gate.state.value.requirement,
        )
        job.cancel()
    }

    @Test
    fun softSnoozeExpiresAfterWindowOrHigherRecommendedVersion() = runTest {
        var nowMs = 1_000L * oneDayMs
        val storage = TestPreferenceStore()
        val config = ConfigSession(
            keys = UpdateConfigKeys.all,
            storage = storage,
            namespace = "test_snooze",
        )
        config.start()
        config.setOverride(UpdateConfigKeys.recommendedVersion, "1.2.0")
        val gate = UpdateGateSession(
            installedVersionName = "1.0.0",
            configSession = config,
            storage = storage,
            clockMillis = { nowMs },
            namespace = "test_snooze",
        )
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { gate.start() }

        assertTrue(gate.state.value.requirement is UpdateRequirement.SoftRecommended)
        gate.snoozeSoftUpdate()
        assertEquals(UpdateRequirement.UpToDate, gate.state.value.requirement)

        // Higher recommended version breaks snooze immediately.
        config.setOverride(UpdateConfigKeys.recommendedVersion, "1.3.0")
        assertEquals(
            UpdateRequirement.SoftRecommended(
                installedVersion = SemVer(
                    major = 1,
                    minor = 0,
                    patch = 0,
                ),
                targetVersion = SemVer(
                    major = 1,
                    minor = 3,
                    patch = 0,
                ),
            ),
            gate.state.value.requirement,
        )

        gate.snoozeSoftUpdate()
        assertEquals(UpdateRequirement.UpToDate, gate.state.value.requirement)

        // Advance past 7-day snooze window and re-evaluate via new session instance.
        nowMs += 8L * oneDayMs
        val relaunchedGate = UpdateGateSession(
            installedVersionName = "1.0.0",
            configSession = config,
            storage = storage,
            clockMillis = { nowMs },
            namespace = "test_snooze",
        )
        val relaunchJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { relaunchedGate.start() }

        assertTrue(relaunchedGate.state.value.requirement is UpdateRequirement.SoftRecommended)
        job.cancel()
        relaunchJob.cancel()
    }

    @Test
    fun remoteConfigSettledWaitsForInFlightFetchWhileConfigLoadedIsTrue() = runTest {
        val deferred = CompletableDeferred<Map<String, String>>()
        val storage = TestPreferenceStore()
        val config = ConfigSession(
            keys = UpdateConfigKeys.all,
            storage = storage,
            remoteSource = RemoteConfigSource { deferred.await() },
            namespace = "test_settled",
        )
        val gate = UpdateGateSession(
            installedVersionName = "1.0.0",
            configSession = config,
            storage = storage,
            namespace = "test_settled",
        )
        val gateJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { gate.start() }
        val configJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { config.start() }

        assertTrue(gate.state.value.configLoaded)
        assertFalse(gate.state.value.remoteConfigSettled)

        deferred.complete(mapOf("min_supported_version" to "2.0.0"))
        assertTrue(gate.state.value.remoteConfigSettled)
        assertTrue(gate.state.value.requirement is UpdateRequirement.ForceRequired)

        configJob.cancel()
        gateJob.cancel()
    }

    @Test
    fun backwardClockSkewDoesNotKeepSoftUpdateSnoozedIndefinitely() = runTest {
        var nowMs = 1_000L * oneDayMs
        val storage = TestPreferenceStore()
        val config = ConfigSession(
            keys = UpdateConfigKeys.all,
            storage = storage,
            namespace = "test_snooze_skew",
        )
        config.start()
        config.setOverride(UpdateConfigKeys.recommendedVersion, "1.2.0")
        val gate = UpdateGateSession(
            installedVersionName = "1.0.0",
            configSession = config,
            storage = storage,
            clockMillis = { nowMs },
            namespace = "test_snooze_skew",
        )
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { gate.start() }

        gate.snoozeSoftUpdate()
        assertEquals(UpdateRequirement.UpToDate, gate.state.value.requirement)

        // Simulate backward clock jump before re-evaluating on relaunch.
        nowMs -= 2L * oneDayMs
        val relaunchedGate = UpdateGateSession(
            installedVersionName = "1.0.0",
            configSession = config,
            storage = storage,
            clockMillis = { nowMs },
            namespace = "test_snooze_skew",
        )
        val relaunchJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { relaunchedGate.start() }

        assertTrue(relaunchedGate.state.value.requirement is UpdateRequirement.SoftRecommended)
        job.cancel()
        relaunchJob.cancel()
    }
}
