package ankka.javasdk.routes;

import ankka.javasdk.annotations.Get;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.HttpEndpoint;

public class Closed extends HttpEndpoint {

  @Override
  protected Acl acl() {
    return Acl.denyAll();
  }

  @Get("/closed")
  public String closed() {
    return "never";
  }
}
