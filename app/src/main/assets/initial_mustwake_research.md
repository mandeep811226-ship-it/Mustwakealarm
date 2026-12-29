# Initial MustWake Research — supplied by user

This is an initial hypothesis document, not verified findings. Re-check every claim against the connected repository and current Android documentation.

## Topics to investigate
- Exact alarm scheduling and runtime permission handling on Android 12+ / target SDK 36.
- Full-screen intent permission and fallback notification behavior on Android 14+.
- Alarm audio attributes and Bluetooth/headphone routing. Do not assume USAGE_ALARM alone forces the built-in speaker; validate Android routing APIs and device behavior.
- OEM battery optimization guidance. Do not promise that ignoring battery optimization guarantees survival.
- Exported component security. Inspect the actual manifest; exported components with intent filters may be required for accessibility/system integration and should not be blindly disabled.
- Accessibility-service scope, disclosure, Play policy and user control. Do not treat accessibility as a general anti-uninstall mechanism.
- Local diagnostic privacy, log redaction and API key storage.
- WorkManager constraints and execution limits for persistent research jobs.

## Important corrections to verify
- Do not blindly replace AlarmManager scheduling with setAlarmClock(). Verify exact-alarm permission requirements and semantics for the app's actual alarm design and API levels.
- Do not blindly force speaker output through AudioManager communication-device APIs; those APIs are designed for communication routing and may be inappropriate for alarm playback.
- Confirm full-screen-intent behavior using NotificationManager.canUseFullScreenIntent() on supported Android versions and provide a functional notification fallback.
- Confirm each receiver's actual exported requirement from its role, manifest filters and platform contract.

## Required report format
For every finding provide: severity, exact file and line or workflow evidence, verified observation vs assumption, reproduction/test, impact, recommended fix, regression risk, and confidence. Explicitly list evidence that could not be collected.
