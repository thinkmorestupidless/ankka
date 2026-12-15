package ankka.kotlin.codec

import ankka.javasdk.Done
import ankka.javasdk.Personal
import ankka.javasdk.annotations.Command
import ankka.javasdk.annotations.ComponentId
import ankka.javasdk.annotations.Query
import ankka.javasdk.codec.Manifest
import ankka.javasdk.component.EventSourcedEntity
import ankka.javasdk.effect.Effect
import ankka.javasdk.effect.ReadOnlyEffect
import ankka.kotlin.personal
import ankka.kotlin.subject

data class KotlinPlayer(val email: Personal<String>?)

@Manifest("player-registered")
data class KotlinPlayerRegistered(val playerId: String, val email: Personal<String>, val currency: String)

/** `players` in Kotlin (feature 042): a registration whose email is a personal field. */
@ComponentId("player")
class KotlinPlayers : EventSourcedEntity<KotlinPlayer, KotlinPlayerRegistered>() {
    override fun emptyState() = KotlinPlayer(null)

    override fun applyEvent(state: KotlinPlayer, event: KotlinPlayerRegistered) = KotlinPlayer(event.email)

    @Command("register")
    fun register(email: String): Effect<Done> {
        val id = context().entityId()
        return effects().persist(KotlinPlayerRegistered(id, personal(subject("player/$id"), email), "EUR")).thenDone()
    }

    /** The email, `erased` once the player is, or `none`. */
    @Query("email")
    fun email(): ReadOnlyEffect<String> = effects().reply(currentState().email?.orElse("erased") ?: "none")
}
