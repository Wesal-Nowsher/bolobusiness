# Bolo Business — Android MVP

Native Kotlin + Jetpack Compose Android app with local Room/SQLite storage. No Supabase.

## Features
- Dark green dashboard matching the provided design
- Customers, orders, payments and reports
- Business amounts in Bahraini dinars, stored as integer fils
- Android speech recognition language selection: English, Urdu, Arabic
- Editable transcription and AI command interpretation over an optional HTTPS endpoint
- **Review and confirm** before database writes
- Debug APK via GitHub Actions

## Run
Open project in Android Studio with JDK 17 or open the Actions tab to build the APK. Android 8+ is supported.

## AI endpoint
Configure **Settings > HTTPS AI parser URL**. Request: `{"text":"Ahmed paid 5 dinars"}`. Expected JSON response:

```json
{"action":"add_payment","customer":"Ahmed","amount":"5.000","description":"","deliveryDate":"","phone":"","reply":""}
```

Actions: `add_customer`, `add_order`, `add_payment`, `lookup`, `unknown`.
`lookup` is reserved and is not implemented yet. The new customer must be created before an order or payment is saved.

Use a small HTTPS proxy to invoke Gemini or Groq. **Never embed API keys in a client APK.** Require structured JSON, restrict actions, impose rate limits, and give the user a chance to confirm all changes. Arabic/Urdu voice recognition availability depends on the phone's recognition service and may require internet.

## Free / low-cost AI
- Google Gemini API free tier: subject to account, region, model, and quota; check current conditions.
- Groq developer free plan: rate limited and not intended as an unlimited production allowance.
- Local rule-based parser: free but limited command flexibility.
- On-device small language model: no per-request fee, but practical support for Arabic and Urdu depends heavily on hardware/model.

## Known limitations
This is an MVP, not accounting-ready. No secure encrypted backup, multi-device sync, user accounts, payment-to-order allocation, edit/delete screens, or subscription activation. No AI service is bundled; without a configured parser URL, voice transcription can work but AI-driven storage will not. Record data can be lost if the application is uninstalled. Dashboard 'Today's sales' currently shows the day's received payments.
