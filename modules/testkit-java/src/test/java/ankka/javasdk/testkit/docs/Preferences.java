package ankka.javasdk.testkit.docs;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.codec.Manifest;
import ankka.javasdk.component.KeyValueEntity;
import ankka.javasdk.effect.Effect;
import ankka.javasdk.effect.ReadOnlyEffect;

/** A traveller's preferences, one entity per traveller, read by the activity agent. */
@ComponentId("preferences")
public class Preferences extends KeyValueEntity<Preferences.State> {

  @Manifest("preferences")
  public record State(String summary) {}

  @Override
  protected State emptyState() {
    return new State("no preferences recorded");
  }

  @Command("set")
  public Effect<Done> set(String summary) {
    return effects().updateState(new State(summary)).thenReply(Done.DONE);
  }

  @Query("get")
  public ReadOnlyEffect<State> get() {
    return effects().reply(currentState());
  }
}
