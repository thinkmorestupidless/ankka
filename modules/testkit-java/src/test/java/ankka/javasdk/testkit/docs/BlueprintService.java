package ankka.javasdk.testkit.docs;

import ankka.agent.javasdk.Agents;
import ankka.agent.javasdk.JudgmentProvider;
import ankka.agent.javasdk.ModelProvider;
import ankka.javasdk.Ankka;
import ankka.javasdk.ServiceBuilder;
import ankka.javasdk.cart.ShoppingCart;

/** A service that runs the guide's blueprint. */
public final class BlueprintService {

  private BlueprintService() {}

  // docs:start runtime
  public static ServiceBuilder service(ModelProvider model, JudgmentProvider judge) {
    return Ankka.service("guide")
        .withModule(
            Agents.module()
                .withModelProvider(model)
                .withJudgments(judge)
                .withBlueprints(GuideBlueprints::registry))
        .register(ShoppingCart.class);
  }
  // docs:end runtime
}
