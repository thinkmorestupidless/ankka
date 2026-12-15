package ankka.javasdk.testkit.docs;

import ankka.agent.javasdk.Agent;
import ankka.agent.javasdk.AgentEffect;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;

// docs:start naming-a-provider
/** Routes a question to a team, on a provider other than the service's default. */
@ComponentId("triage")
public class Triage extends Agent {

  @Command("route")
  public AgentEffect<String> route(String question) {
    return effects()
        .model(Providers.GPT)
        .systemMessage("Say which team should answer.")
        .userMessage(question)
        .thenReply();
  }
}
// docs:end naming-a-provider
