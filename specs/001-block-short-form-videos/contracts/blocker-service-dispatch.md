# Contract: BlockerService event dispatch

The accessibility service is the only actor that performs the Back action.

## Dispatch flow (per accessibility event)

1. Read `event.packageName`.
2. If `packageName` is not one of the three configured packages, ignore the event.
3. Otherwise select the detector mapped to that package.
4. Check the per-package cooldown; if within 800-1000ms of the last Back for that
   package, ignore the event.
5. Call `detector.isShortFormScreen(root)`.
   - `true` -> record the action time, then `performGlobalAction(GLOBAL_ACTION_BACK)`.
   - `false` for Instagram -> while Instagram stays on a Home-like screen,
     retry the navigation continuously: if `feed_tab` is selected (or no other
     known tab is selected while Home and Messages are visible), activate
     `direct_tab` (Direct messages), then confirm that Messages becomes
     selected. If accessibility clicks are ignored, fall back to an injected
     tap at the Messages tab's screen coordinates. Do not redirect while the
     user is on a short-form screen or another app.
   - `false` for other apps or any exception -> do nothing.
6. Recycle the root node in `finally`.

## Guarantees

- At most one Back per package per cooldown window.
- No Back in any app outside the configured package list.
- Instagram Home navigation uses only tab identifiers and visible,
  selected/activated/checked state; message content is never inspected.
- A missing or delayed accessibility tree at Instagram startup is retried
  continuously while Home remains on screen; retries stop when Messages is
  selected, the user leaves Instagram, or a short-form screen appears.
- A watchdog alarm re-checks the required permissions (accessibility, battery,
  notifications) every few hours and posts an alert notification when any of
  them is missing; the notification is removed once they are restored.
- A detector exception never crashes the service.