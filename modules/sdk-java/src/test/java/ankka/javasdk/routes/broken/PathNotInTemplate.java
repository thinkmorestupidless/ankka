package ankka.javasdk.routes.broken;

import ankka.javasdk.annotations.*;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.HttpEndpoint;
import ankka.javasdk.routes.Thing;

public class PathNotInTemplate extends HttpEndpoint {
  @Override
  protected Acl acl() {
    return Acl.allowAll();
  }

  @Get("/x/{a}")
  public String m(@Path("b") String b) { return b; }
}
