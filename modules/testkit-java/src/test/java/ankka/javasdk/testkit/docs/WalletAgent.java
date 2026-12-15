package ankka.javasdk.testkit.docs;

import ankka.agent.javasdk.Agent;
import ankka.agent.javasdk.AgentEffect;
import ankka.agent.javasdk.FunctionTool;
import ankka.javasdk.annotations.Command;
import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.annotations.Describe;

// docs:start service-call-tool
/** A support agent whose tool reads a balance from the wallet service, as its own service. */
@ComponentId("wallet-agent")
public class WalletAgent extends Agent {

  public record Customer(@Describe("The customer whose balance to read.") String customer) {}

  private final FunctionTool readBalance =
      FunctionTool.of(
          "read_balance",
          "Reads a customer's wallet balance.",
          Customer.class,
          c -> services().of("wallet").getText("/wallet/balances/" + c.customer()));

  @Command("ask")
  public AgentEffect<String> ask(String question) {
    return effects()
        .systemMessage("You answer questions about customers' wallets.")
        .userMessage(question)
        .tools(readBalance)
        .thenReply();
  }
}
// docs:end service-call-tool
