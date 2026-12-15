package ankka.javasdk.testkit.docs;

import ankka.javasdk.Done;
import ankka.javasdk.cart.LineItem;
import ankka.javasdk.cart.ShoppingCart;
import ankka.javasdk.client.ComponentClient;
import ankka.javasdk.client.ReplicationStatus;
import ankka.javasdk.component.GraphDelta;
import ankka.javasdk.reference.CartEvent;
import ankka.javasdk.reference.CartGraph;
import ankka.javasdk.reference.CheckoutFanout;
import ankka.javasdk.reference.Fanned;
import ankka.javasdk.testkit.ConsumerResult;
import ankka.javasdk.testkit.ConsumerTestKit;
import ankka.javasdk.testkit.EventSourcedTestKit;
import ankka.javasdk.testkit.KeyValueEntityTestKit;
import ankka.javasdk.testkit.Result;
import ankka.javasdk.testkit.kinds.Ledger;
import java.util.List;

/** The test kit calls the pages show, as a Java test writes them; the suites check the answers. */
public final class KitSamples {

  private KitSamples() {}

  // docs:start entity-kit
  public static Result<Done> addItem() {
    var kit = EventSourcedTestKit.of(ShoppingCart.class, "cart-1");
    var result = kit.call(ShoppingCart::addItem, new LineItem("p1", "Widget", 2));

    // result.reply() is Done, and result.events() is [ItemAdded(LineItem("p1", "Widget", 2))]
    return result;
  }
  // docs:end entity-kit

  // docs:start follower-kit
  public static Ledger.State followerState() {
    var kit = EventSourcedTestKit.follower(Ledger.class, "l1", "leipzig", "bratislava");
    kit.replay("leipzig", List.of(new Ledger.Entered("created"), new Ledger.Entered("frame")));
    return kit.call(Ledger::get).reply();
  }
  // docs:end follower-kit

  // docs:start replication-status
  public static ReplicationStatus status(ComponentClient client) {
    var status = client.forEventSourcedEntity("shared").replication(Ledger.class);
    status.home(); // Optional.of("leipzig")
    status.replicationSet(); // Set.of("leipzig", "vienna")
    status.position(); // how many records this copy holds
    return status;
  }
  // docs:end replication-status

  // docs:start consumer-test
  public static ConsumerResult<Fanned> fanout() {
    var kit = ConsumerTestKit.of(CheckoutFanout.class);
    var result = kit.onMessage(new CartEvent.CheckedOut(), "c1", 4);

    // result.payloads() is [Fanned(1), Fanned(2), Fanned(3)];
    // result.recordKeys() is [c1, second:c1, c1]: the key a message named, else its subject;
    // result.messages().get(2).metadata().get("x-n") is "3".
    return result;
  }
  // docs:end consumer-test

  // docs:start graph-test
  public static List<GraphDelta> checkoutDeltas() {
    var kit = ConsumerTestKit.graph(CartGraph.class);
    var deltas = kit.onMessage(new CartEvent.CheckedOut(), "c1", 4);

    // The keys are node:cart:c1, node:checkout:c1 and edge:checked-out:c1, every one at version
    // 4; the cart's checkedOut property is true; the edge is CHECKED_OUT from cart:c1 to
    // checkout:c1.
    return deltas;
  }
  // docs:end graph-test

  // docs:start key-value-test
  public static Result<Done> recordCheckout() {
    var kit = KeyValueEntityTestKit.of(CheckoutLog.class, "c1");
    var result = kit.call(CheckoutLog::record, 1_700_000_000_000L);

    // result.reply() is Done, and result.state() is CheckoutRecord("c1", 1700000000000, true)
    return result;
  }
  // docs:end key-value-test
}
