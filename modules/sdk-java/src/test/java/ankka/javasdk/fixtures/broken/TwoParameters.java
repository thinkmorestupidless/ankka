package ankka.javasdk.fixtures.broken;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.component.KeyValueEntity;
import ankka.javasdk.effect.Effect;
import ankka.javasdk.effect.ReadOnlyEffect;

/** A handler with two parameters. */
@ComponentId("two")
public class TwoParameters extends KeyValueEntity<String> {
  @Command("set")
  public Effect<Done> set(String a, String b) {
    return effects().updateState(a + b).thenDone();
  }
}
