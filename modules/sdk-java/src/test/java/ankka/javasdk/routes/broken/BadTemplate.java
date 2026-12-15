package ankka.javasdk.routes.broken;

import ankka.javasdk.annotations.*;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.HttpEndpoint;
import ankka.javasdk.routes.Thing;

public class BadTemplate extends HttpEndpoint {
  @Override
  protected Acl acl() {
    return Acl.allowAll();
  }

  @Get("/x/{a}b")
  public String m() { return ""; }
}
