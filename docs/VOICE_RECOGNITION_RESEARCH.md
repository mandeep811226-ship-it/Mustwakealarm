# MustWake voice recognition: research and architecture decision

Research snapshot: 2026-12-31

## Product constraints

- Voice counting is user-enrolled and phrase-specific (currently Waheguru).
- Recognition must run on-device with no network fallback.
- A count is accepted only for a complete phrase; partial speech, room noise, and enrolled negative examples must not increment progress.
- The microphone is opened only during an active, user-started practice session. This is not an always-listening hotword service.
- False positives are more damaging than a missed phrase because they can incorrectly complete a wake mission.

## Repository and community comparison

| Approach | Strength | Mismatch / risk for MustWake |
|---|---|---|
| Current MFCC + DTW personal templates | Works with a user's own phrase and enrolled examples; small runtime; transparent scores and deterministic offline execution | Sensitive to microphone placement, room acoustics, speaking-rate and pronunciation variation; needs stronger test corpus and calibration |
| local-wake (st-matskevich/local-wake) | Uses a compact (~2.4 MB) pretrained speech-embedding ONNX model plus DTW; conceptually improves speaker/phonetic robustness without requiring a fixed keyword classifier | Python-oriented reference; Android preprocessing/runtime integration and licensing/model provenance must be verified before shipping; model is not a drop-in Android artifact |
| sherpa-onnx (k2-fsa) | Broad Android support; local ASR, VAD, KWS and speech processing; supports multiple CPU architectures | KWS models are generally trained keyword classifiers, not an automatic personal-voice enrollment solution; adding ASR introduces model size, latency and false-transcription risks |
| openWakeWord Android ports | ONNX pipeline runs locally; small built-in model assets; Android-oriented examples | Commonly exposes fixed built-in phrases such as Hey Jarvis/Alexa/Hey Mycroft; not equivalent to arbitrary user-recorded Waheguru enrollment |
| Porcupine | Efficient Android wake-word engine with custom keyword model tooling | External model-generation workflow and product licensing/API terms need explicit review; not the best first fit for this personal, offline, user-trained phrase workflow |
| Vosk | Offline Android speech recognition and grammar restriction | ASR transcript matching is not speaker verification; short multilingual devotional phrases can be mis-transcribed or hallucinated from noisy audio |

## Community findings

- Android developers report that the public Android hotword API is not available to ordinary third-party apps as a general always-on service. MustWake should keep microphone capture limited to the foreground, active practice session and not promise background always-listening.
- Community implementations repeatedly identify microphone arbitration, Android audio effects, device-specific audio routing and native ABI coverage as sources of bugs. The app should instrument recorder start/stop, route, sample rate, AGC/AEC/NS state, and time from alarm pause to microphone capture.
- One Android audio handoff project reports a short handoff grace period after releasing an audio engine. Treat this as a device-dependent experiment, not a guaranteed Android requirement; measure on real phones rather than hard-code a large delay.

## Decision

Keep the current MFCC + DTW engine as the production path for this iteration. It is the only compared approach already shaped around user-enrolled utterances and a local negative-example set. Do not replace it with a fixed wake-word model or ASR transcript matching.

Retain these safeguards:
1. At least six target utterances and three non-target utterances during enrollment.
2. Strict majority support across target templates.
3. Full-phrase acceptance only; partial matches never count.
4. Negative-example matching before accepting a positive match.
5. Session count changes only after a successful transactional database update.
6. No raw audio or transcript content in persistent diagnostics.

## Next controlled experiment (not a production dependency)

Prototype the local-wake speech embedding front-end behind an experimental interface only after verifying model license, exact input sample format, ONNX Runtime Android packaging and model provenance. Compare it against the current MFCC baseline using a held-out corpus from multiple recording sessions, distances across target/non-target pairs, false accepts per hour, false rejects, CPU time, peak memory and APK size. Do not switch engines based on a few successful clips.

## References

- local-wake: https://github.com/st-matskevich/local-wake
- sherpa-onnx: https://github.com/k2-fsa/sherpa-onnx
- openWakeWord Android: https://github.com/msnilsen/openwakeword-android
- openWakeWord Android demo: https://github.com/icommori/openwakeword_android_demo
- Porcupine Android: https://github.com/Picovoice/porcupine
- Reddit: Android on-device wake-word service discussion: https://www.reddit.com/r/androiddev/comments/1x6ich9/building_a_wakeword_voice_assistant_as_an_android/
- Reddit: offline Android voice assistant using Vosk: https://www.reddit.com/r/androiddev/comments/1qvd8m2
- Reddit: Android AudioRecord handoff and microphone arbitration: https://www.reddit.com/r/androiddev/comments/1tr5ww3
