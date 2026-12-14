# Improvement log

Automatic improvement passes record what they changed here, so later passes don't repeat work.
New features are never built automatically; they're opened as `Proposal:` issues instead.

## 2026-12-14 17:00 UTC
- **Fixed: connecting could hang forever.** If the rig accepted the Bluetooth link but never
  finished listing its services, the 10 s timeout escaped as a cancellation instead of a failure.
  The screen stayed on "Connecting…" and the automatic reconnect loop stopped for good.
  Timeouts during setup are now ordinary failures, so the app shows the error and keeps retrying.
- **Fixed: a failed setup left the rig half-connected.** The link is now dropped when setup fails
  (a connected rig stops advertising, so nothing could find it again until Bluetooth was toggled).
- Test: `ConnectFailureTest` (fails on the old code, passes now). No change to anything sent to the rig.

## 2026-12-14 18:00 UTC
- **Fixed: "cycles left" could read too high.** When the app joined a heat cycle that was already
  running (it reconnected, or was reopened, while the coil was on), it logged that partial cycle as
  complete. Its starting battery % was taken partway through, so the recorded drain was too low and
  the estimate too optimistic. Such cycles are now marked incomplete and left out of the estimate,
  like cycles cut off by a disconnect. They still appear in History.
- Test: `CycleTrackerTest` (fails on the old code, passes now). No change to anything sent to the rig.
