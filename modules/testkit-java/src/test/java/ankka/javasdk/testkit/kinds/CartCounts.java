package ankka.javasdk.testkit.kinds;

import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Source;
import ankka.javasdk.cart.CartEvent;
import ankka.javasdk.cart.ShoppingCart;
import ankka.javasdk.client.ViewQuery;
import ankka.javasdk.component.KeyedChange;
import ankka.javasdk.component.KeyedView;
import ankka.javasdk.effect.KeyedViewEffect;
import java.util.Map;

/** How many lines name each product, counted by asking the view's own declared query. */
@ComponentId("cart-counts")
public class CartCounts extends KeyedView<CartCounts.Row> {

  public record Row(String product, int lines) {}

  public static final ViewQuery OF_PRODUCT =
      ViewQuery.declare(
          "of-product",
          "SELECT payload FROM "
              + ViewQuery.tableOf(CartCounts.class)
              + " WHERE payload::jsonb->>'product' = :product");

  @Source(ShoppingCart.class)
  public KeyedViewEffect<Row> onCart(CartEvent event, KeyedChange<Row> change) {
    if (event instanceof CartEvent.ItemAdded added) {
      String product = added.item().productId();
      int known =
          change.rows().ask(OF_PRODUCT, Map.of("product", product)).stream()
              .mapToInt(Row::lines)
              .sum();
      return effects().updateRow(product, new Row(product, known + 1));
    }
    return effects().ignore();
  }
}
