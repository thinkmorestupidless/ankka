package ankka.javasdk.routes.broken;

import ankka.javasdk.annotations.Get;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.HttpEndpoint;

public class Twice extends HttpEndpoint {
  @Override
  protected Acl acl() {
    return Acl.allowAll();
  }

  @Get("/x/{a}")
  public String first(String a) {
    return a;
  }

  @Get("/x/{b}")
  public String second(String b) {
    return b;
  }
}
