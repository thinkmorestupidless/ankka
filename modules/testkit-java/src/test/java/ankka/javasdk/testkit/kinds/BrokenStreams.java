package ankka.javasdk.testkit.kinds;

import ankka.javasdk.annotations.Post;
import ankka.javasdk.annotations.Socket;
import ankka.javasdk.annotations.Sse;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.HttpEndpoint;
import ankka.javasdk.http.StreamedBody;

/** Stream routes declared wrongly, each refused at start. */
public class BrokenStreams extends HttpEndpoint {

  @Override
  protected Acl acl() {
    return Acl.allowAll();
  }

  @Sse("/broken/events")
  public String events() {
    return "not a stream";
  }

  @Socket("/broken/socket")
  public void socket() {}

  @Post("/broken/upload")
  public String upload(StreamedBody body) {
    return "";
  }
}
