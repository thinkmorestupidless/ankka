package ankka.javasdk.testkit.docs;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Body;
import ankka.javasdk.annotations.Delete;
import ankka.javasdk.annotations.Get;
import ankka.javasdk.annotations.Post;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.HttpEndpoint;
import ankka.javasdk.http.Problem;
import ankka.javasdk.http.ProblemException;

// docs:start endpoint
/**
 * Where a person gives the service a credential it must keep. The value goes to the secret store
 * and nowhere else: not to an entity, so it reaches no journal, snapshot or view.
 */
public class CredentialsRoutes extends HttpEndpoint {

  public record KeepSecret(String name, String value) {}

  @Override
  protected Acl acl() {
    return Acl.allowAll();
  }

  @Post("/credentials")
  public Done keep(@Body KeepSecret request) {
    secrets().put(request.name(), request.value());
    return Done.done();
  }

  // The name is a query parameter because it may hold a slash.
  @Get("/credentials")
  public String read() {
    var name = request().requiredQuery("name");
    return secrets()
        .get(name)
        .orElseThrow(() -> new ProblemException(Problem.notFound("no secret '" + name + "'")));
  }

  @Delete("/credentials")
  public Done remove() {
    secrets().delete(request().requiredQuery("name"));
    return Done.done();
  }
}
// docs:end endpoint
