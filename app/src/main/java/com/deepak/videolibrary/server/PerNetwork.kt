package com.deepak.videolibrary.server

/**
 * Something that is only true on one network (the link's measured speed): a new one is made when the device moves to
 * another. The first network heard of is only noted, as nothing was measured on another one before it. Told on the
 * network callback's thread and read on others.
 */
class PerNetwork<T>(private val make: () -> T) {
    private var network: Long? = null
    private var value: T = make()

    val current: T @Synchronized get() = value

    @Synchronized
    fun on(network: Long) {
        val before = this.network
        this.network = network
        if (before != null && before != network) value = make()
    }
}
