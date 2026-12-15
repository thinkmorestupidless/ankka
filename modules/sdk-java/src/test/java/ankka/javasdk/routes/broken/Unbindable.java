package ankka.javasdk.routes.broken;

import ankka.javasdk.annotations.*;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.HttpEndpoint;
import ankka.javasdk.routes.Thing;

public class Unbindable extends HttpEndpoint {
  @Override
  protected Acl acl() {
    return Acl.allowAll();
  }

  @Get("/x")
  public String m(@QueryParam("t") Thing t) { return ""; }
}
