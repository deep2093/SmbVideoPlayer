package com.deepak.videolibrary.server

/**
 * Something that is only true on one network (the link's measured speed): a new one is made when the device moves to
 * another. Also for the first network heard of: after a cold start the app can't be told its first one, so something may
 * have been measured there already. Told on the network callback's thread and read on others.
 */
class PerNetwork<T>(private val make: () -> T) {
    private var network: Long? = null
    private var value: T = make()

    val current: T @Synchronized get() = value

    @Synchronized
    fun on(network: Long) {
        if (this.network != network) value = make()
        this.network = network
    }
}
