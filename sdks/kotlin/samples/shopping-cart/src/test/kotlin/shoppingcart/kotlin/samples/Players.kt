package shoppingcart.kotlin.samples

import ankka.javasdk.Done
import ankka.javasdk.Personal
import ankka.javasdk.annotations.Command
import ankka.javasdk.annotations.ComponentId
import ankka.javasdk.annotations.Query
import ankka.javasdk.codec.Manifest
import ankka.javasdk.component.EventSourcedEntity
import ankka.javasdk.effect.Effect
import ankka.javasdk.effect.ReadOnlyEffect
import ankka.kotlin.dsl.effects
// docs:start marking
import ankka.kotlin.personal
import ankka.kotlin.subject

// docs:end marking
// docs:start personal-entity
/** A player, whose email is a personal field: sealed under the player's key wherever it is kept. */
@Manifest("player")
data class Player(val email: Personal<String>? = null)

// docs:start marking
@Manifest("player-registered")
data class PlayerRegistered(val playerId: String, val email: Personal<String>, val currency: String)
// docs:end marking

@ComponentId("player")
class PlayerEntity : EventSourcedEntity<Player, PlayerRegistered>() {
    override fun emptyState() = Player()

    override fun applyEvent(state: Player, event: PlayerRegistered) = Player(event.email)

    // docs:start marking

    @Command("register")
    fun register(email: String): Effect<Done> = effects {
        val id = context().entityId()
        persist(PlayerRegistered(id, personal(subject("player/$id"), email), "EUR")).thenDone()
    }
    // docs:end marking

    /** The email as it reads now: its value, `erased` once the player is erased, or `none`. */
    @Query("email")
    fun email(): ReadOnlyEffect<String> = effects {
        reply(
            when (val email = currentState().email) {
                null -> "none"
                is Personal.Present -> email.value()
                is Personal.Erased -> "erased"
            }
        )
    }
}
// docs:end personal-entity
