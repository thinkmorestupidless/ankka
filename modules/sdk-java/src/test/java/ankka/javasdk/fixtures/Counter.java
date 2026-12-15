package ankka.javasdk.fixtures;

import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.component.KeyValueEntity;
import ankka.javasdk.effect.Effect;
import ankka.javasdk.effect.ReadOnlyEffect;

/** A key value entity holding a number. */
@ComponentId("counter")
public class Counter extends KeyValueEntity<Long> {

  @Override
  protected Long emptyState() {
    return 0L;
  }

  @Command("increase")
  public Effect<Long> increase(int by) {
    return effects().updateState(currentState() + by).thenReplyState();
  }

  @Query("get")
  public ReadOnlyEffect<Long> get() {
    return effects().reply(currentState());
  }
}
