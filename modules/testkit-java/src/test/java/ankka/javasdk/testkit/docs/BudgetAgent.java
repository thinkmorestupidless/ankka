package ankka.javasdk.testkit.docs;

import ankka.agent.javasdk.Agent;
import ankka.agent.javasdk.AgentEffect;
import ankka.agent.javasdk.AgentSettings;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;

/** Estimates a daily budget for a destination; its role names it in the shared session. */
@ComponentId("budget-agent")
public class BudgetAgent extends Agent {

  @Override
  protected AgentSettings settings() {
    return AgentSettings.defaults().role("budget");
  }

  @Command("consult")
  public AgentEffect<String> consult(String destination) {
    return effects()
        .systemMessage("You are a concise budget specialist. Answer in one sentence.")
        .userMessage("What should I budget per day in " + destination + "?")
        .thenReply();
  }
}
