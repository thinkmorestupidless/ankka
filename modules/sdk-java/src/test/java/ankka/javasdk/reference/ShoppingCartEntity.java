package ankka.javasdk.reference;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.annotations.SnapshotEvery;
import ankka.javasdk.component.EventSourcedEntity;
import ankka.javasdk.effect.Effect;
import ankka.javasdk.effect.ReadOnlyEffect;
import ankka.javasdk.http.Problem;

/** The cart: the Scala reference's {@code ShoppingCartEntity}, handler for handler. */
@ComponentId("shopping-cart")
@SnapshotEvery(3)
public class ShoppingCartEntity extends EventSourcedEntity<ShoppingCart, CartEvent> {

  private static final Problem CHECKED_OUT = Problem.conflict("cart is already checked out");

  @Override
  protected ShoppingCart emptyState() {
    return ShoppingCart.empty(context().entityId());
  }

  @Override
  protected ShoppingCart applyEvent(ShoppingCart state, CartEvent event) {
    return switch (event) {
      case CartEvent.ItemAdded added -> state.addItem(added.item());
      case CartEvent.ItemRemoved removed -> state.removeItem(removed.productId());
      case CartEvent.CheckedOut ignored -> state.checkOut();
      case CartEvent.Discarded ignored -> state;
    };
  }

  @Command("add-item")
  public Effect<Done> addItem(LineItem item) {
    if (currentState().checkedOut()) return effects().error(CHECKED_OUT);
    if (item.quantity() <= 0) return effects().error("quantity must be greater than zero");
    return effects().persist(new CartEvent.ItemAdded(item)).thenDone();
  }

  @Command("remove-item")
  public Effect<Done> removeItem(String productId) {
    if (currentState().checkedOut()) return effects().error(CHECKED_OUT);
    if (!currentState().holds(productId))
      return effects().error(Problem.notFound("cart does not contain '" + productId + "'"));
    return effects().persist(new CartEvent.ItemRemoved(productId)).thenDone();
  }

  @Command("checkout")
  public Effect<ShoppingCart> checkout() {
    if (currentState().checkedOut()) return effects().error(CHECKED_OUT);
    if (currentState().items().isEmpty()) return effects().error("cannot check out an empty cart");
    return effects().persist(new CartEvent.CheckedOut()).thenReplyState();
  }

  @Command("discard")
  public Effect<Done> discard() {
    if (currentState().checkedOut()) return effects().error(CHECKED_OUT);
    return effects().persist(new CartEvent.Discarded()).thenDelete().thenDone();
  }

  @Query("get-cart")
  public ReadOnlyEffect<ShoppingCart> getCart() {
    return effects().reply(currentState());
  }

  @Query("total-quantity")
  public ReadOnlyEffect<Integer> totalQuantity() {
    return effects().reply(currentState().totalQuantity());
  }
}
