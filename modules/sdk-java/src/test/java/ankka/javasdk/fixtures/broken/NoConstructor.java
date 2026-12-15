package ankka.javasdk.fixtures.broken;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.component.KeyValueEntity;
import ankka.javasdk.effect.Effect;
import ankka.javasdk.effect.ReadOnlyEffect;

/** Has no constructor the platform can call. */
@ComponentId("no-constructor")
public class NoConstructor extends KeyValueEntity<String> {
  public NoConstructor(String required) {}
}
