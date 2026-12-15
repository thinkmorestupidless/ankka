package ankka.javasdk.fixtures;

import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.component.KeyValueEntity;
import ankka.javasdk.effect.ReadOnlyEffect;

/** A component no service registers. */
@ComponentId("unregistered")
public class Unregistered extends KeyValueEntity<String> {
  @Query("name")
  public ReadOnlyEffect<String> name() {
    return effects().reply("");
  }
}
