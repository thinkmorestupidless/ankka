package ankka.javasdk.routes.broken;

import ankka.javasdk.annotations.*;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.HttpEndpoint;
import ankka.javasdk.routes.Thing;

public class Unbound extends HttpEndpoint {
  @Override
  protected Acl acl() {
    return Acl.allowAll();
  }

  @Get("/x/{a}")
  public String m() { return ""; }
}
