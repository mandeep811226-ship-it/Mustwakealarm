# Supabase setup for MustWake

## Required GitHub Actions secrets
- `SUPABASE_URL`: Project URL
- `SUPABASE_PUBLISHABLE_KEY`: Publishable key (the older dashboard may label this anon/public)

Never add a Supabase secret/service_role key to the Android app.

## 1. Create the tables
Open Supabase Dashboard → SQL Editor → New query. Paste and run
`supabase/migrations/20261231_000001_mustwake_analytics.sql`.

The migration creates user-scoped wake, practice and diagnostic tables, RLS policies,
and the `wake_daily_summary` view. It intentionally does not store audio, transcripts,
recognition text, passwords, or free-form diagnostic details.

## 2. Enable Email + Password
Supabase Dashboard → Authentication → Sign In / Providers → Email.
Enable Email provider. Keep email confirmation enabled for production; users must
verify their email before first sign-in. Configure a working SMTP provider before
public distribution if the built-in email service limits are insufficient.

## 3. Enable Google sign-in (one-time provider setup)
Supabase Dashboard → Authentication → Sign In / Providers → Google.
In Google Cloud Console create OAuth credentials for a Web application. Add the
Supabase callback URL shown on the Google provider setup page to the Google OAuth
client's Authorized redirect URIs. Paste the Google Web Client ID and Client Secret
into Supabase's Google provider settings and enable the provider.

Then open Authentication → URL Configuration → Redirect URLs and allow:
`mustwake://auth/callback`

Do not put the Google Client Secret in GitHub or the Android app.

## 4. Build
Pushes to main build the debug APK and attach it as the `MustWake-debug-apk`
workflow artifact. The Supabase URL and publishable key are injected from GitHub
Actions secrets at build time. These are public client configuration, not database
authorization; RLS and authenticated user JWTs enforce access.

## Important behaviour
- Room remains the immediate local store; the worker uploads local history when online.
- Cloud history is tied to the Supabase Auth user ID, not email text.
- Local history is bound to the first account that syncs it. Signing into another
  account on the same installation will not upload the first account's local records.
- A successful sync is required before uninstalling to preserve unsynced local-only events.
- Free Supabase projects may pause after inactivity and Free backups are limited; export
  important data periodically.
