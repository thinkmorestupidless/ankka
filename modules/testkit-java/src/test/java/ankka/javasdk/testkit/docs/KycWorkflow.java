package ankka.javasdk.testkit.docs;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Step;
import ankka.javasdk.component.Workflow;
import ankka.javasdk.effect.Effect;
import ankka.javasdk.effect.StepEffect;

/** Decides on an applicant; another workflow starts it and waits for its end. */
@ComponentId("kyc")
public class KycWorkflow extends Workflow<KycWorkflow.Kyc> {

  public record Kyc(String applicant, String decision) {}

  @Override
  protected Kyc emptyState() {
    return new Kyc("", "");
  }

  @Command("start")
  public Effect<Done> start(String applicant) {
    return effects()
        .updateState(new Kyc(applicant, ""))
        .transitionTo(KycWorkflow::check, applicant)
        .thenDone();
  }

  @Step("check")
  public StepEffect check(String applicant) {
    var decision = applicant.startsWith("bad") ? "declined" : "approved";
    return stepEffects().updateState(new Kyc(applicant, decision)).thenEnd();
  }
}
