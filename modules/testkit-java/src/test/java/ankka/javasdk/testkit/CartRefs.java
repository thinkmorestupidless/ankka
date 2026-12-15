package ankka.javasdk.testkit;

import ankka.javasdk.Done;
import ankka.javasdk.cart.CartState;
import ankka.javasdk.cart.LineItem;
import ankka.javasdk.cart.ShoppingCart;
import ankka.javasdk.client.CommandRef;
import ankka.javasdk.client.NoArgRef;
import ankka.javasdk.fixtures.Counter;

/** Method references to the fixtures' handlers, as a Java test writes them. */
final class CartRefs {

  static final CommandRef<ShoppingCart, LineItem, Done> addItem = ShoppingCart::addItem;
  static final CommandRef<ShoppingCart, String, Done> removeItem = ShoppingCart::removeItem;
  static final NoArgRef<ShoppingCart, Done> checkout = ShoppingCart::checkout;
  static final NoArgRef<ShoppingCart, CartState> getCart = ShoppingCart::getCart;
  static final CommandRef<Counter, Integer, Long> increase = Counter::increase;
  static final NoArgRef<Counter, Long> counterGet = Counter::get;

  private CartRefs() {}
}
