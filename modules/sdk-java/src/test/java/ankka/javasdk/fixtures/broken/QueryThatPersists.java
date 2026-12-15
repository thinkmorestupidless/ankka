package ankka.javasdk.fixtures.broken;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.component.KeyValueEntity;
import ankka.javasdk.effect.Effect;
import ankka.javasdk.effect.ReadOnlyEffect;

/** A query whose return type could persist. */
@ComponentId("persisting-query")
public class QueryThatPersists extends KeyValueEntity<String> {
  @Query("get")
  public Effect<String> get() {
    return effects().updateState("x").thenReplyState();
  }
}
