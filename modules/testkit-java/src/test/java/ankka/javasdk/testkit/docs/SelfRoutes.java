package ankka.javasdk.testkit.docs;

import ankka.javasdk.annotations.Get;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.Callers;
import ankka.javasdk.http.HttpEndpoint;

/** Another instance of this very service, and nothing else. */
public class SelfRoutes extends HttpEndpoint {

  @Override
  protected Acl acl() {
    return Acl.allowCallers(Callers.self());
  }

  @Get("/callers/only-self")
  public String onlySelf() {
    return "admitted: myself";
  }
}
