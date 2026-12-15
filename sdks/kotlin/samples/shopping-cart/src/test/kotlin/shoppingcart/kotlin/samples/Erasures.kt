package shoppingcart.kotlin.samples

import ankka.javasdk.Ankka
import ankka.javasdk.ServiceBuilder
import ankka.javasdk.annotations.Post
import ankka.javasdk.erasure.ErasureAsk
import ankka.javasdk.erasure.ErasureReport
import ankka.javasdk.http.Acl
import ankka.javasdk.http.HttpEndpoint
import ankka.kotlin.subject

// docs:start erasure-handler
/** The players service, whose part of an erasure is the subject's objects in its bucket. */
fun players(): ServiceBuilder =
    Ankka.service("players")
        .register(PlayerEntity::class.java)
        .withErasureHandler { ctx, subject ->
            ErasureReport.of(ctx.storage().defaultBucket().erase(subject))
        }
// docs:end erasure-handler

/** Asks for an erasure as the service, when its domain decides a player is to be forgotten. */
class ForgetEndpoint : HttpEndpoint() {
    override fun acl(): Acl = Acl.allowAll()

    @Post("/forget/{id}")
    fun forget(id: String): String {
        // docs:start ask
        val asked = erasures().ask(
            subject("player/$id"),
            ErasureAsk.defaults().withReason("aml-retention").withCorrelation("closure-4411"),
        )
        // docs:end ask
        return "${asked.id()} ${asked.state()}"
    }
}
