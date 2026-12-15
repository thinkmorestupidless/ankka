package ankka.javasdk.rename;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.cart.CartEvent;
import ankka.javasdk.cart.CartState;
import ankka.javasdk.cart.LineItem;
import ankka.javasdk.component.EventSourcedEntity;
import ankka.javasdk.effect.Effect;
import ankka.javasdk.effect.ReadOnlyEffect;

/** The cart after its developer renamed {@code addItem} to {@code putItem}; the wire name stays. */
@ComponentId("shopping-cart")
public class RenamedCart extends EventSourcedEntity<CartState, CartEvent> {

  @Override
  protected CartState emptyState() {
    return CartState.empty(context().entityId());
  }

  @Command("add-item")
  public Effect<Done> putItem(LineItem item) {
    return effects().persist(new CartEvent.ItemAdded(item)).thenDone();
  }

  @Query("get-cart")
  public ReadOnlyEffect<CartState> getCart() {
    return effects().reply(currentState());
  }

  @Override
  protected CartState applyEvent(CartState state, CartEvent event) {
    return switch (event) {
      case CartEvent.ItemAdded added -> state.addItem(added.item());
      case CartEvent.ItemRemoved removed -> state.removeItem(removed.productId());
      case CartEvent.CheckedOut ignored -> state.onCheckedOut();
      case CartEvent.Discarded ignored -> state;
    };
  }
}
