package ankka.javasdk.reference;

import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.component.EventSourcedEntity;
import ankka.javasdk.effect.Effect;

/** The right of the keyed view's two sources: it counts what it noted. */
@ComponentId("joined-right")
public class JoinedRight extends EventSourcedEntity<Integer, Noted> {

  @Override
  protected Integer emptyState() {
    return 0;
  }

  @Override
  protected Integer applyEvent(Integer state, Noted event) {
    return state + 1;
  }

  @Command("record")
  public Effect<String> record(String text) {
    return effects().persist(new Noted(text)).thenReply("recorded");
  }
}
