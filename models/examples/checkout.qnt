// -*- mode: Bluespec; -*-
// The example of docs/build/protocol-models.md: a reader's own service, not a part of ankka. An order
// that a checkout workflow pays for and a timer cancels when it stays unpaid.
//
// What the model leaves out: stock, a payment the provider declines, and the length of the timer's
// delay. A model has no clock, so the timer may fire at any moment after the order is placed.
//
// mirrors: nothing yet, an example of a service's own protocol with no code of ankka's behind it
//
// check: asDesigned violates safe
// check: orderHolds holds safe
// check: failoverRefunds holds safe
// docs:start model
module checkout {
  // The order refuses the timer's cancellation once a checkout has started.
  const ORDER_HOLDS: bool
  // The workflow's failover step refunds a payment it could not confirm.
  const FAILOVER_REFUNDS: bool

  // The order entity: "Placed", "CheckingOut", "Paid" or "Cancelled".
  var order: str
  // The step the checkout workflow is on: "NotStarted", "Charge", "Confirm", "Refund" or "Ended".
  var workflow: str
  // What the payment provider holds.
  var charged: bool
  var refunded: bool

  action init = all {
    order' = "Placed",
    workflow' = "NotStarted",
    charged' = false,
    refunded' = false,
  }

  /// The workflow's start: one command to the order, which checks and changes in one action.
  action start = all {
    workflow == "NotStarted",
    order == "Placed",
    order' = if (ORDER_HOLDS) "CheckingOut" else order,
    workflow' = "Charge",
    charged' = charged,
    refunded' = refunded,
  }

  /// The charge step acts. Its transition is not recorded yet, so it may act again: the provider
  /// is given the workflow id as the idempotency key, and a second charge changes nothing.
  action chargeActs = all {
    workflow == "Charge",
    charged' = true,
    order' = order,
    workflow' = workflow,
    refunded' = refunded,
  }

  /// The charge step's transition is recorded.
  action chargeRecorded = all {
    workflow == "Charge",
    charged,
    workflow' = "Confirm",
    order' = order,
    charged' = charged,
    refunded' = refunded,
  }

  /// The confirm step: the order records the payment, or refuses because it was cancelled.
  action confirm = all {
    workflow == "Confirm",
    order' = if (order == "Cancelled") order else "Paid",
    workflow' = if (order == "Cancelled" and FAILOVER_REFUNDS) "Refund" else "Ended",
    charged' = charged,
    refunded' = refunded,
  }

  /// The failover step.
  action refund = all {
    workflow == "Refund",
    refunded' = true,
    workflow' = "Ended",
    order' = order,
    charged' = charged,
  }

  /// The timed action: it asks the order to cancel, and the order agrees only while it is "Placed".
  action timerFires = all {
    order == "Placed",
    order' = "Cancelled",
    workflow' = workflow,
    charged' = charged,
    refunded' = refunded,
  }

  /// Nothing is left to do.
  action finished = all {
    workflow == "Ended" or order == "Cancelled",
    order' = order,
    workflow' = workflow,
    charged' = charged,
    refunded' = refunded,
  }

  action step = any { start, chargeActs, chargeRecorded, confirm, refund, timerFires, finished }

  /// A customer is never left charged for an order that was cancelled.
  val safe = not(order == "Cancelled" and workflow == "Ended" and charged and not(refunded))
}

// The design as first written: nothing stops the timer between the charge and the confirmation.
module asDesigned {
  import checkout(ORDER_HOLDS = false, FAILOVER_REFUNDS = false).*
}

// One fix: the order knows a checkout is under way and refuses the timer.
module orderHolds {
  import checkout(ORDER_HOLDS = true, FAILOVER_REFUNDS = false).*
}

// The other: the timer may still win, and the workflow gives the money back.
module failoverRefunds {
  import checkout(ORDER_HOLDS = false, FAILOVER_REFUNDS = true).*
}
// docs:end model
