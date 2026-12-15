package ankka.javasdk.component;

import ankka.javasdk.client.ComponentClient;
import ankka.javasdk.client.ServiceClients;
import ankka.javasdk.secret.SecretStore;
import ankka.javasdk.storage.ObjectStorage;
import ankka.javasdk.timer.Timers;
import java.time.Clock;
import java.time.Instant;

/** What a timed action knows while a timer runs it. */
public interface TimerContext {

  /** The timer's name, as it was scheduled. */
  String timerName();

  /** How many attempts at this due time failed before this one. */
  int previousAttempts();

  /** The time this run is for; a retry is told the same. */
  Instant dueTime();

  /** The clock the timer fired by, to read as now so a test that moves it moves the action too. */
  Clock clock();

  /** The service's timers, to schedule what comes next. */
  Timers timers();

  ComponentClient componentClient();

  ServiceClients services();

  SecretStore secrets();

  ObjectStorage storage();
}
