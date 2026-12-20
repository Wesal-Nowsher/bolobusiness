# Bolo Business Android MVP
Kotlin/Compose and local Room SQLite. Android 8+.
## APK
Open Actions > Android debug APK > latest successful run > bolo-business-debug-apk. Extract app-debug.apk and install on a test Android device (allow installation from the selected source). Debug builds are not production releases.
## Setup
Open the menu, select English, Urdu or Arabic, enter the existing BOLO_TEST_TOKEN from Vercel (not the Gemini API key) and save. The client calls https://bolobusiness.vercel.app/api/command with an Authorization: Bearer header. The token is encrypted with Android Keystore at rest. The Gemini key remains server-only. Speech recognition availability depends on the installed Android voice engine; typing works as fallback.
## Records
Add a customer manually in Customers or using an AI command. Voice and manual orders/payments require confirmation and an existing customer. Names are normalized and aliases can be saved explicitly when choosing a customer; no automatic cross-script identity merging. Duplicate normalized names and duplicate nonempty phone digits are blocked. BHD amounts are stored as integer fils. Outstanding is calculated per customer; advances are not applied to other customers. Reports show totals and today's receipts.
## Backup
Use menu > Export backup to save local JSON via Android's document picker; it contains private records but no credentials. Keep the plaintext file secure. Restore replaces all business records after explicit confirmation, validates references and uses a single database transaction. Back up before restoring. No cloud database or automatic backup.
## Limitations
MVP for testing, not production accounting: no invoice allocation, editing/deleting transactions, multi-device sync, full UI translation or secure per-shop subscription authentication. Use only the test token for development; rotate it if exposed. Hosted speech and Gemini may process commands remotely. Confirm all interpreted transactions before saving.
