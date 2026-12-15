package ankka.kotlin.reference

import ankka.javasdk.annotations.Body
import ankka.javasdk.annotations.Delete
import ankka.javasdk.annotations.Get
import ankka.javasdk.annotations.Post
import ankka.javasdk.codec.Manifest
import ankka.javasdk.http.Acl
import ankka.javasdk.http.HttpEndpoint
import ankka.javasdk.mcp.ClientKeyRequest
import ankka.javasdk.mcp.ClientKeySummary
import ankka.javasdk.mcp.Expiry
import ankka.javasdk.mcp.IssuedClientKey
import java.util.Optional

/** The reference's own routes over its client keys, as a product would write them. */
// docs:start mcp-keys
class McpKeysEndpoint : HttpEndpoint() {

    /** What a post is asked to issue: a key that never expires, for the cases. */
    @Manifest("mcp-key-request")
    data class McpKeyRequest(val subject: String, val scope: Set<String>?, val attributes: Map<String, String>?)

    override fun acl(): Acl = Acl.allowAll()

    @Post("/mcp-keys")
    fun issue(@Body body: McpKeyRequest): IssuedClientKey =
        clientKeys().issue(
            ClientKeyRequest(
                body.subject,
                Expiry.never(),
                Optional.empty(),
                body.scope ?: emptySet(),
                body.attributes ?: emptyMap(),
                Optional.empty(),
            )
        )

    @Get("/mcp-keys")
    fun list(): List<ClientKeySummary> = clientKeys().list()

    @Delete("/mcp-keys/{id}")
    fun revoke(id: String): String {
        clientKeys().revoke(id)
        return "revoked"
    }
}
// docs:end mcp-keys
