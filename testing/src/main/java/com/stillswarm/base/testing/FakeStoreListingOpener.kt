package com.stillswarm.base.testing

import android.content.Context
import com.stillswarm.base.growth.StoreListingOpener

/** Deterministic in-memory [StoreListingOpener] for unit tests and demos. */
class FakeStoreListingOpener(
    var succeeds: Boolean = true,
) : StoreListingOpener {
    var openCount: Int = 0
        private set

    private val mutableOpenedPackages = mutableListOf<String>()
    val openedPackages: List<String>
        get() = mutableOpenedPackages.toList()

    override fun openStoreListing(context: Context): Boolean {
        openCount += 1
        mutableOpenedPackages.add(context.packageName)
        return succeeds
    }

    fun reset() {
        openCount = 0
        mutableOpenedPackages.clear()
    }
}
