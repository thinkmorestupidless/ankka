package ankka.javasdk.fixtures.broken;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.component.KeyValueEntity;
import ankka.javasdk.effect.Effect;
import ankka.javasdk.effect.ReadOnlyEffect;

/** A handler whose parameter has no serializer. */
@ComponentId("no-serializer")
public class NoSerializer extends KeyValueEntity<String> {
  public static final class Payload {
    public String text = "";
  }

  @Command("set")
  public Effect<Done> set(Payload p) {
    return effects().updateState(p.text).thenDone();
  }
}
