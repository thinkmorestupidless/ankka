package ankka.javasdk.reference;

import ankka.javasdk.annotations.Get;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.Callers;
import ankka.javasdk.http.HttpEndpoint;

/** Whoever the project granted this route to. */
public class GrantedCallersEndpoint extends HttpEndpoint {

  @Override
  protected Acl acl() {
    return Acl.allowCallers(Callers.granted());
  }

  @Get("/callers/granted")
  public String granted() {
    return "granted";
  }
}
