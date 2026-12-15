package ankka.javasdk.reference;

import ankka.javasdk.annotations.Get;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.Callers;
import ankka.javasdk.http.HttpEndpoint;

/** Says who called: admits the internet and the service {@code orders}. */
public class CallersEndpoint extends HttpEndpoint {

  @Override
  protected Acl acl() {
    return Acl.allowCallers(Callers.internet(), Callers.service("orders"));
  }

  @Get("/callers/whoami")
  public String whoami() {
    return Wire.callerWord(caller());
  }
}
