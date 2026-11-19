// A scriptable `AirshipChannelGateway` (EH-2526 Phase 8, decision 4) — the iOS fake: holds
// readiness callbacks until `becomeReady`, keeps a tag list that `editTags` mutates, records every
// call in order and lets a test change the channel id (from any thread). No Airship instance, no
// `takeOff`, no credentials.
package com.eventhubhq.adapters.airship

internal class FakeAirshipGateway(tags: List<String> = emptyList()) : AirshipChannelGateway {

    sealed interface Call {
        data class EditTags(val add: List<String>, val remove: List<String>) : Call
        data class Track(val name: String, val properties: Map<String, String>) : Call
    }

    @Volatile
    override var isReady: Boolean = false
        private set

    @Volatile
    private var currentChannelId: String? = null

    private val tagList = tags.toMutableList()
    private val recorded = mutableListOf<Call>()
    private val readyCallbacks = mutableListOf<() -> Unit>()
    private val listeners = mutableListOf<(String) -> Unit>()

    /** Every listener ever added, removed or not — to replay a late Airship delivery. */
    val everyListener: MutableList<(String) -> Unit> = mutableListOf()

    /** Every `onReady` registration, fired or not. */
    var onReadyRegistrations: Int = 0
        private set

    val calls: List<Call> get() = recorded.toList()

    val trackedEvents: List<Call.Track> get() = recorded.filterIsInstance<Call.Track>()

    val activeListeners: Int get() = synchronized(listeners) { listeners.size }

    // region Driving

    /** `takeOff` completed: pending `onReady` callbacks fire in registration order. */
    fun becomeReady(channelId: String? = null) {
        isReady = true
        currentChannelId = channelId
        val callbacks = readyCallbacks.toList()
        readyCallbacks.clear()
        callbacks.forEach { it() }
    }

    /** Airship got a new channel id; listeners are called on the calling thread. */
    fun changeChannelId(id: String) {
        currentChannelId = id
        synchronized(listeners) { listeners.toList() }.forEach { it(id) }
    }

    fun clearCalls() = recorded.clear()

    // endregion

    // region AirshipChannelGateway

    override fun onReady(callback: () -> Unit) {
        onReadyRegistrations += 1
        if (isReady) callback() else readyCallbacks += callback
    }

    override val channelId: String?
        get() {
            check(isReady) { "Airship instance before takeOff" }
            return currentChannelId
        }

    override fun addChannelIdListener(listener: (String) -> Unit): AirshipChannelGateway.Subscription {
        check(isReady) { "Airship instance before takeOff" }
        synchronized(listeners) { listeners += listener }
        everyListener += listener
        return AirshipChannelGateway.Subscription { synchronized(listeners) { listeners -= listener } }
    }

    override val tags: List<String>
        get() {
            check(isReady) { "Airship instance before takeOff" }
            return tagList.toList()
        }

    override fun editTags(add: List<String>, remove: List<String>) {
        check(isReady) { "Airship instance before takeOff" }
        recorded += Call.EditTags(add, remove)
        tagList.removeAll(remove.toSet())
        add.forEach { if (it !in tagList) tagList += it }
    }

    override fun track(eventName: String, properties: Map<String, String>) {
        check(isReady) { "Airship instance before takeOff" }
        recorded += Call.Track(eventName, properties)
    }

    // endregion
}
