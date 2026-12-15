package ankka.kotlin.agent.samples

import ankka.javasdk.annotations.Sse
import ankka.javasdk.http.Acl
import ankka.javasdk.http.HttpEndpoint
import ankka.javasdk.http.SseEvent
import ankka.kotlin.agent.forAgent
import ankka.kotlin.agent.streamFlow
import ankka.kotlin.agent.streamRef
import ankka.kotlin.suspend.asPublisher
import java.util.concurrent.Flow
import kotlinx.coroutines.flow.map

/** Serves the weather agent's streamed reply as server-sent events. */
class ChatEndpoint : HttpEndpoint() {
    override fun acl(): Acl = Acl.allowAll()

    // docs:start sse
    @Sse("/chat/{session}")
    fun chat(session: String): Flow.Publisher<SseEvent> =
        componentClient()
            .forAgent(session)
            .streamFlow(streamRef(WeatherAgent::chat), "What is the weather?")
            .map { SseEvent.text(it) }
            .asPublisher()
    // docs:end sse
}
