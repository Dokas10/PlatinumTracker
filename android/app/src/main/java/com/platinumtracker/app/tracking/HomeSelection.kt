package com.platinumtracker.app.tracking

internal val TrackedGame.membershipKey: String get() = "$appId@$addedAt"

internal data class HomeSelection(val pin: String? = null, val last: String? = null) {
    fun featured(snapshot: TrackingSnapshot): TrackedGame? {
        val active = snapshot.items.filter { it.state == JourneyState.Active }
        return active.find { it.membershipKey == pin }
            ?: active.find { it.membershipKey == last }
            ?: active.maxWithOrNull(compareBy<TrackedGame> { it.addedAt }.thenBy { it.appId })
    }

    fun reconcile(snapshot: TrackingSnapshot): HomeSelection {
        val retained = snapshot.items.map { it.membershipKey }.toSet()
        return HomeSelection(pin?.takeIf { it in retained }, last?.takeIf { it in retained })
    }
}

internal enum class HomeAction { View, Pin, Unpin }
