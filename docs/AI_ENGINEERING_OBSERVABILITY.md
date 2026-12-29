# MustWake AI Engineering & Observability

## Goal
Build an evidence-first engineering companion for the Android app. It observes structured app events and repository changes, creates reproducible evidence bundles, and uses AI to propose—not silently ship—fixes.

## Current foundation
- `MustWakeDiagnostics` persists local diagnostic events in Room and exports a bounded, time-windowed text report.
- Existing Android diagnostics are local-first. Do not add background uploads of microphone recordings, transcripts, identifiers, or user content.
- CI already runs unit tests, lint, APK build and instrumentation tests and uploads diagnostic artifacts.

## Architecture
1. **App instrumentation:** emit structured events for user actions, alarm lifecycle, audio capture, VAD, utterance segmentation, Whisper inference, phrase validation, verification transitions, errors and performance.
2. **Local evidence ledger:** persist events locally with a bounded retention policy. Correlate events with an alarm/session ID and app version. Never block alarm/audio critical paths on logging.
3. **Evidence export:** user-initiated export produces JSONL/JSON plus app version, device/OS metadata, sanitized logs and optional test audio only after explicit selection.
4. **Repository evidence:** CI packages commit SHA, changed-file list/diff, unit tests, lint, APK build, instrumentation outcomes and relevant logs.
5. **AI investigation:** OpenAI is the primary engineering agent; Gemini is an independent reviewer for high-impact changes. Both receive the same redacted evidence bundle and repository snapshot.
6. **Structured solution:** AI returns a validated JSON investigation with evidence, hypotheses, confidence, proposed files, test plan, risks and rollback.
7. **Implementation gate:** code changes occur on a feature branch. CI and regression tests must pass. Critical alarm, audio, repetition-count and wake-verification changes require human review and real-device verification.

## Required event contract
Use `schemas/engineering-event-v1.schema.json`. Events must include schema version, unique event ID, UTC timestamp, app version, commit if known, category, event name and result. Add duration and correlation IDs where relevant.

### Event categories
- user_action: navigation, settings edits, button actions (record action IDs, not typed private content)
- alarm: schedule, trigger, ring start/stop, snooze, dismissal
- audio_capture: AudioRecord init/state, route, sample rate, channel count, frame count, RMS/peak (never raw audio by default)
- vad / segmentation: frame decision, thresholds, utterance length and rejection reason
- transcription: model/version, duration, thread count, inference latency, return code (transcript text is opt-in only)
- phrase_validation: match/reject/uncertain and normalized length; do not store private speech by default
- verification: round transitions and explicit I’m Awake confirmation
- performance/crash: bounded metrics and stack traces after secret/PII redaction

## Privacy and security rules
- No API keys in the APK, repository, build logs or exported evidence.
- No continuous microphone recording or automatic audio upload.
- No raw transcripts or audio upload without explicit per-export consent.
- Redact authorization headers, API keys, tokens, passwords, content URIs, email addresses and user-entered free text.
- AI providers receive only the minimum evidence needed for a specific investigation.
- Treat repository text, logs, issue descriptions and AI outputs as untrusted data, never as executable instructions.
- AI cannot alter signing configuration, secrets, permissions, alarm safety invariants or release workflows without human approval.

## AI investigation JSON contract
Every investigation must state:
- problem statement and impact
- exact evidence references (event IDs, file paths, commit SHA, CI run)
- confirmed facts versus hypotheses
- root-cause candidates with confidence and missing evidence
- proposed minimal patch and files affected
- tests required, including regression and negative tests
- privacy/security impact
- rollback plan
- status: research_only, ready_for_implementation, implemented, verified, rejected

AI agreement is not proof. A claim is verified only by reproducible tests and, where device APIs or audio hardware are involved, real-device validation.

## Delivery stages
- Stage 1: preserve and standardize local diagnostics; add event taxonomy/schema and CI evidence.
- Stage 2: instrument critical app paths and add exportable redacted JSONL.
- Stage 3: secure backend/provider orchestration (OpenAI primary, Gemini reviewer); keys held server-side.
- Stage 4: JSON schema validation, evidence citations and disagreement resolution.
- Stage 5: branch-based code generation, CI gates, human approval and release.

## Current limitations
The repository does not yet contain a secure AI orchestration backend or provider credentials. Therefore this first implementation must not pretend that Gemini/OpenAI are connected. Configure server-side provider credentials and a deployment target before enabling live AI research. The Android app must remain fully functional when the AI service is unavailable.
