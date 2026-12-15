package ankka.javasdk.testkit.docs;

import ankka.javasdk.Done;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Query;
import ankka.javasdk.annotations.Step;
import ankka.javasdk.component.Workflow;
import ankka.javasdk.effect.Effect;
import ankka.javasdk.effect.ReadOnlyEffect;
import ankka.javasdk.effect.StepEffect;
import java.time.Duration;

/** Onboards an applicant: a step starts the KYC workflow and waits for its decision. */
@ComponentId("onboarding")
public class OnboardingWorkflow extends Workflow<OnboardingWorkflow.Onboarding> {

  public record Onboarding(String applicant, String status) {}

  static final Duration VERIFY_TIMEOUT = Duration.ofSeconds(20);

  @Override
  protected Onboarding emptyState() {
    return new Onboarding("", "new");
  }

  @Command("start")
  public Effect<Done> start(String applicant) {
    return effects()
        .updateState(new Onboarding(applicant, "verifying"))
        .transitionTo(OnboardingWorkflow::verify)
        .thenDone();
  }

  // docs:start step-awaits
  @Step("verify")
  public StepEffect verify() {
    var kyc =
        context()
            .componentClient()
            .forWorkflow("kyc-" + context().entityId())
            .callThenAwaitEnd(KycWorkflow::start, VERIFY_TIMEOUT)
            .invoke(currentState().applicant());
    return kyc.decision().equals("approved")
        ? stepEffects().thenTransitionTo(OnboardingWorkflow::welcome)
        : stepEffects().thenTransitionTo(OnboardingWorkflow::decline);
  }
  // docs:end step-awaits

  @Step("welcome")
  public StepEffect welcome() {
    return stepEffects()
        .updateState(new Onboarding(currentState().applicant(), "welcomed"))
        .thenEnd();
  }

  @Step("decline")
  public StepEffect decline() {
    return stepEffects()
        .updateState(new Onboarding(currentState().applicant(), "declined"))
        .thenEnd();
  }

  @Query("get")
  public ReadOnlyEffect<Onboarding> get() {
    return effects().reply(currentState());
  }
}
