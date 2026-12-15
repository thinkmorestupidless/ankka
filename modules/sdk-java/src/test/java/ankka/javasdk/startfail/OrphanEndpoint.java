package ankka.javasdk.startfail;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Body;
import ankka.javasdk.annotations.Post;
import ankka.javasdk.cart.LineItem;
import ankka.javasdk.cart.ShoppingCart;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.HttpEndpoint;
import java.util.concurrent.atomic.AtomicInteger;

/** Calls the cart, which the service under test does not register. Counts what it is asked. */
public class OrphanEndpoint extends HttpEndpoint {

  public static final AtomicInteger requests = new AtomicInteger();

  @Override
  protected Acl acl() {
    return Acl.allowAll();
  }

  @Post("/carts/{id}/items")
  public Done addItem(String id, @Body LineItem item) {
    requests.incrementAndGet();
    return componentClient().forEventSourcedEntity(id).call(ShoppingCart::addItem).invoke(item);
  }
}
