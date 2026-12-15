package shoppingcart.javasdk;

import ankka.javasdk.annotations.Get;
import ankka.javasdk.annotations.Refuses;
import ankka.javasdk.http.Acl;
import ankka.javasdk.http.HttpEndpoint;
import ankka.javasdk.http.Problem;
import ankka.javasdk.http.ProblemException;

/** The checkouts this service has read back from the topic, by cart id. */
public class CheckoutsSeenEndpoint extends HttpEndpoint {

  @Override
  protected Acl acl() {
    return Acl.allowAll();
  }

  @Get("/checkouts-seen/{cartId}")
  @Refuses(status = 404, reason = "no checkout of the cart has been read")
  public CheckoutsSeen.CheckoutSeen get(String cartId) {
    return viewClient()
        .forView(CheckoutsSeen.class)
        .get(cartId)
        .orElseThrow(
            () ->
                new ProblemException(
                    Problem.notFound("no checkout of '" + cartId + "' has been read")));
  }
}
