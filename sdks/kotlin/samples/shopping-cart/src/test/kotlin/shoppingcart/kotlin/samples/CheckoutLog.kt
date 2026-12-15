package shoppingcart.kotlin.samples

import ankka.javasdk.Done
import ankka.javasdk.annotations.Command
import ankka.javasdk.annotations.ComponentId
import ankka.javasdk.annotations.Query
import ankka.javasdk.codec.Manifest
import ankka.javasdk.component.KeyValueEntity
import ankka.javasdk.effect.Effect
import ankka.javasdk.effect.ReadOnlyEffect
import ankka.kotlin.dsl.effects

/** When a cart was checked out, and whether the notice went out. */
@Manifest("checkout-record")
data class CheckoutRecord(val cartId: String, val at: Long = 0, val notified: Boolean = false)

// docs:start key-value
/**
 * Where the notifier records checkouts: a key value entity per cart holding when it happened.
 *
 * Nothing needs to know how the record came to be, only what it is now, so this stores the latest
 * value rather than a journal of events. The cart itself is the opposite case, and is event sourced.
 */
@ComponentId("checkout-log")
class CheckoutLog : KeyValueEntity<CheckoutRecord>() {
    private val cartId: String
        get() = context().entityId()

    override fun emptyState() = CheckoutRecord(cartId)

    @Command("record")
    fun record(at: Long): Effect<Done> = effects { updateState(CheckoutRecord(cartId, at, notified = true)).thenDone() }

    @Query("get")
    fun get(): ReadOnlyEffect<CheckoutRecord> = effects { reply(currentState()) }
}
// docs:end key-value
