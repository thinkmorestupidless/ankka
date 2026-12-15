package ankka.javasdk.testkit.kinds.broken;

import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.annotations.Replicated;
import ankka.javasdk.annotations.SnapshotEvery;
import ankka.javasdk.component.KeyValueEntity;
import ankka.javasdk.effect.ReadOnlyEffect;

/** A key value entity declared replicated, which only an event sourced entity can be. */
@ComponentId("note")
@Replicated
@SnapshotEvery(-5)
public class ReplicatedNote extends KeyValueEntity<String> {

  @Query("get")
  public ReadOnlyEffect<String> get() {
    return effects().reply(currentState());
  }
}
