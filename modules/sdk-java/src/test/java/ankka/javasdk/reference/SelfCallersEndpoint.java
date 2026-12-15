package ankka.javasdk.reference;

import ankka.javasdk.annotations.Get;
import ankka.javasdk.annotations.Sse;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.Callers;
import ankka.javasdk.http.HttpEndpoint;
import ankka.javasdk.http.SseEvent;
import java.util.stream.Stream;

/** The {@code /callers} routes only the service itself may call. */
public class SelfCallersEndpoint extends HttpEndpoint {

  @Override
  protected Acl acl() {
    return Acl.allowCallers(Callers.self());
  }

  @Get("/callers/self")
  public String self() {
    return "self";
  }

  @Sse("/callers/events")
  public Stream<SseEvent> events() {
    return Stream.of(SseEvent.text("tick"));
  }
}
