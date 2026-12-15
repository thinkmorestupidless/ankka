package ankka.javasdk.reference;

import ankka.javasdk.annotations.ComponentId;
import ankka.javasdk.component.ChangeSource;
import ankka.javasdk.component.Consumer;
import ankka.javasdk.component.Publication;
import ankka.javasdk.effect.ConsumerEffect;
import java.util.Optional;

/** Publishes nothing; declared to show a consumer given mirrored changes discovers so. */
@ComponentId("vehicle-feed")
public class VehicleFeed
    extends Consumer<ReplicatedVehicle.StepAdded, ReplicatedVehicle.StepAdded> {

  @Override
  protected ChangeSource<ReplicatedVehicle.StepAdded> source() {
    return ChangeSource.of(ReplicatedVehicle.class);
  }

  @Override
  protected Optional<Publication> publishes() {
    return Optional.of(Publication.to("conformance-vehicle-steps"));
  }

  @Override
  protected boolean mirroredChanges() {
    return true;
  }

  @Override
  protected ConsumerEffect<ReplicatedVehicle.StepAdded> onChange(
      ReplicatedVehicle.StepAdded message) {
    return effects().ignore();
  }
}
