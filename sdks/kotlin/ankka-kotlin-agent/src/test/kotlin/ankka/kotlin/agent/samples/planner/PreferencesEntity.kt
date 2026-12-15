package ankka.kotlin.agent.samples.planner

import ankka.javasdk.Done
import ankka.javasdk.annotations.Command
import ankka.javasdk.annotations.ComponentId
import ankka.javasdk.annotations.Query
import ankka.javasdk.component.KeyValueEntity
import ankka.javasdk.effect.Effect
import ankka.javasdk.effect.ReadOnlyEffect
import ankka.kotlin.dsl.effects
import ankka.kotlin.dsl.thenReply

/** A user's stated preferences, so an agent can be given context it did not ask for. */
@ComponentId("preferences")
class PreferencesEntity : KeyValueEntity<Preferences>() {

    override fun emptyState(): Preferences = Preferences(context().entityId())

    @Command("set")
    fun set(preferences: Preferences): Effect<Done> = effects {
        if (preferences.maxBudget < 0) {
            error("budget cannot be negative")
        } else {
            updateState(preferences.copy(userId = context().entityId())).thenDone()
        }
    }

    @Command("add-like")
    fun addLike(activity: String): Effect<Preferences> = effects {
        if (activity.isBlank()) {
            error("an activity needs a name")
        } else {
            updateState(currentState().copy(likes = (currentState().likes + activity).distinct())) thenReply { it }
        }
    }

    @Query("get")
    fun get(): ReadOnlyEffect<Preferences> = effects { reply(currentState()) }
}
