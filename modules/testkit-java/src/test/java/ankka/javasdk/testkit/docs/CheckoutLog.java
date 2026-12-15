package ankka.javasdk.testkit.docs;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.codec.Manifest;
import ankka.javasdk.component.KeyValueEntity;
import ankka.javasdk.effect.Effect;
import ankka.javasdk.effect.ReadOnlyEffect;

// docs:start key-value
/** When a cart was checked out: the value is the record, and nothing cares how it got there. */
@ComponentId("checkout-log")
public class CheckoutLog extends KeyValueEntity<CheckoutLog.CheckoutRecord> {

  @Manifest("checkout-record")
  public record CheckoutRecord(String cartId, long at, boolean notified) {}

  @Override
  protected CheckoutRecord emptyState() {
    return new CheckoutRecord(context().entityId(), 0L, false);
  }

  @Command("record")
  public Effect<Done> record(Long at) {
    return effects().updateState(new CheckoutRecord(currentState().cartId(), at, true)).thenDone();
  }

  @Query("get")
  public ReadOnlyEffect<CheckoutRecord> get() {
    return effects().reply(currentState());
  }
}
// docs:end key-value
