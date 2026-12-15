package ankka.agent.javasdk;

import ankka.javasdk.client.ComponentClient;
import ankka.javasdk.client.ServiceClients;
import ankka.javasdk.secret.SecretStore;
import ankka.javasdk.storage.ObjectStorage;

/** What a blueprint registry is built from when the service starts: what its tools may call. */
public interface BlueprintContext {

  ComponentClient componentClient();

  ServiceClients services();

  SecretStore secrets();

  ObjectStorage storage();
}
