package ankka.javasdk.fixtures.broken;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.component.KeyValueEntity;
import ankka.javasdk.effect.Effect;
import ankka.javasdk.effect.ReadOnlyEffect;

/** Two handlers with one wire name. */
@ComponentId("duplicate")
public class DuplicateWireName extends KeyValueEntity<String> {
  @Command("add-item")
  public Effect<Done> addItem(String s) {
    return effects().updateState(s).thenDone();
  }

  @Command("add-item")
  public Effect<Done> addAnother(String s) {
    return effects().updateState(s).thenDone();
  }
}
