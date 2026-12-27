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

## 2026-12-14 22:00 UTC
- **Faster, lighter during heat cycles.** The cycle logger rewrote the same "charging" or
  "temperature changed" flag on every status report (about once a second) while a cycle ran.
  Each write made the History list and the battery estimate reload up to 1,000 cycles. Each flag
  is now written once per cycle (in the test: 5 writes in 4.5 s before, 1 now).
- Test: `CycleTrackerTest.chargingDuringACycleIsWrittenOnce`. No change to anything sent to the rig.

## 2026-12-15 03:00 UTC
- **Fixed: restoring a backup left old preset names behind.** Restore replaces the preset library
  and the cycle history, but preset names were only merged, so a name given on this phone that
  wasn't in the backup survived the restore. Names are now replaced too, matching the rest.
- Test: `BackupTest.restoreReplacesNames` (fails on the old code). No change to anything sent to the rig.
- Proposal awaiting the owner: #11 (Quick Settings tile and live session notification).

## 2026-12-15 08:00 UTC
- **Fixed: a ghost "In progress" cycle in History.** If Android closed the app mid-cycle and it was
  reopened within 10 minutes, that cycle stayed "In progress" for good: startup only closed open
  cycles older than 10 minutes. No cycle can be running when the app starts, so every open one is
  now closed then (still not counted towards the battery estimate).
- Test: `OrphanCycleTest` (fails on the old code). No change to anything sent to the rig.

## 2026-12-15 13:00 UTC
- **Fixed (privacy): signing out left your globe pin up.** Sign-out happened first, and only then
  did the app try to remove the pin; the database only lets a signed-in owner remove theirs, so it
  was refused and the pin, with its rough location, stayed visible for up to 3 minutes. The pin is
  now removed before signing out, with a 3 s limit so being offline never holds up signing out.
- Test: `SignOutTest`. No change to anything sent to the rig, and no change to the Firebase rules.

## 2026-12-15 19:00 UTC
- **Fixed: the "Bluetooth is off" and "Allow Bluetooth" screens could get stuck.** They only
  re-checked after their own buttons. Turning Bluetooth on from the quick settings, or granting
  the permission in Android's Settings and coming back, left the screen up until the app was
  restarted. They now re-check on Bluetooth changes and whenever the app comes back to the front,
  and reconnect to the remembered rig once both are cleared.
- **Fixed: "Grant permission" did nothing after two refusals** (Android stops asking). The button
  now says "Open settings" and goes to the app's permission page, with a line saying where to tap.
- Test: `BluetoothGateTest` (fails on the old code). No change to anything sent to the rig and no
  new permissions.

## 2026-12-16 19:00 UTC
- **Fixed: the debug screen's raw command box could send different bytes than typed.** It removed
  any character it didn't recognise and re-paired the remaining digits, so "A B C D" went out as
  AB CD, and a letter O typed for a zero was silently dropped. It now rejects ambiguous input
  (non-hex characters, or a group with an odd number of digits) and the Send button stays off.
  This can only send less than before, never something different.
- Tests: `ProtocolTest.parseHex*` (the rejection test fails on the old code).
- **Fixed (CI): the repository's artifact storage quota is full,** which failed this PR's build
  even though every test passed, and would have stopped new releases (the release job got its APK
  through an artifact). The APK now reaches the release job through the build cache, which has its
  own allowance; the convenience uploads are kept 7 days instead of 14–30 and can no longer fail a
  build.

## 2026-12-19 19:00 UTC
- **Fixed: an update could be lost when two update checks overlapped.** The once-a-minute check,
  the 15-minute background check and the "new build" push could run at the same moment, and each
  downloaded the new APK into the same file. One would wipe the other's half-finished download, so
  the update was dropped (or, with unlucky timing, a broken file was marked ready and failed to
  install). Checks now take turns: the second one waits and finds the update already downloaded.
  A download that can't be saved now reports an error instead of claiming to be ready.
- Test: `AppUpdaterTest.overlappingChecksDownloadOnceAndKeepTheFileIntact` (fails on the old code).
  No change to anything sent to the rig.

## 2026-12-26 16:00 UTC
- **Updated libraries** to their latest stable releases: AndroidX Core 1.20.0, Activity Compose
  1.13.1 and KSP 2.3.16 (bug fixes; no app behaviour changes). Everything else was already current.
- Checked, nothing to change: reconnect back-off, charger alerts, the cycles-left estimator,
  backup restore (temperatures and hold times are clamped before anything reaches the rig) and the
  dial's screen-reader support.
- **Noted for the owner (firmware path, not changed automatically):** a firmware download is only
  checksum-checked when the update server lists a checksum. It does today, but if it ever didn't,
  a wrong file (e.g. a Wi-Fi sign-in page) could be sent to the rig. Raised as a proposal.
## 2026-12-26 20:30 UTC — features + dark glass (owner request)
- Approved proposals: #11 (live heat-cycle notification with +10s/Stop, Quick Settings tile) and #19 (refuse firmware that can't be verified by checksum/size).
- New: session timer ring, at-temperature and hold-ending alerts (vibrate/sound, toggles in Settings), home-screen widget, quick-start favourites (★ a library preset), Insights tab (stats + history + community).
- Restyle: dark glass cards, ambient glow background, bigger type, 5 tabs (Home, Lights, Presets, Insights, Settings).
- New permission: POST_NOTIFICATIONS (asked the first time a heat cycle starts). No new network hosts.
- Tests: 70 pass (new: FirmwareVerifyTest, UsageStatsTest, RemoteControlsTest).
- CI: build once per change (pull requests, and pushes to main) instead of twice, to stay within the private repository's free minutes. The build number is the run number or one past the published build, whichever is higher, so builds published with `scripts/publish-local.sh` (when Actions can't run) never collide.
