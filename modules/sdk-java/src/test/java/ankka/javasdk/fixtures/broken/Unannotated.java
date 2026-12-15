package ankka.javasdk.fixtures.broken;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.component.KeyValueEntity;
import ankka.javasdk.effect.Effect;
import ankka.javasdk.effect.ReadOnlyEffect;

/** A handler-shaped method with no annotation. */
@ComponentId("unannotated")
public class Unannotated extends KeyValueEntity<String> {
  public ReadOnlyEffect<String> get() {
    return effects().reply("");
  }
}
