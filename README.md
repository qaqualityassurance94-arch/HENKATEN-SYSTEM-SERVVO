# Henkaten SERVVO — Android Native (Preview Foundation)

This project starts the migration from the old WebView wrapper to a real Android UI built with Kotlin + Jetpack Compose. It keeps the existing Google Apps Script deployment as the data backend.

## Current foundation included
- Native Android login screen using the existing `Users` sheet login function.
- Server-side session token stored in Apps Script ScriptCache (6-hour TTL); role is derived on the server, not trusted from the app.
- Native bottom navigation: Dashboard, Henkaten, MoM, Safety, 5R.
- Data reading from the existing Sheets-backed functions for Henkaten, MoM, Safety, 5R and Referensi.
- Initial native create forms for Henkaten, MoM, Safety and 5R.
- Native CSV export and Admin ZIP database backup/restore for the five business sheets.
- GitHub Actions workflow to build a debug APK.

## Important: this is the first native migration phase, not full feature parity yet
The project is a working foundation and design direction. The next implementation phase still needs to migrate and test:
- Edit flows and all detailed view/summary screens.
- Photo/document picker and upload flows for every module.
- Full MoM item-row editing, previous-session import and print layout.
- XLSX and PDF report output matching the existing web reports.
- Full backup/restore including binary photo files, not only Drive URLs.
- Fine-grained permission checks and complete regression tests against the live spreadsheet.

Do not replace or remove the existing web app. Both clients are intended to use the same Sheets and Drive files.

## Apps Script setup
1. Open the Apps Script project that currently serves Henkaten SERVVO.
2. Create a new script file, for example `Native_API_Bridge.gs`.
3. Copy the complete contents of the included `Native_API_Bridge.gs` into that new file. Do not replace the existing `Kode.gs`; this bridge calls the existing functions.
4. Save the project.
5. Open **Deploy > Manage deployments** and edit the current Web App deployment as a new version. Keep the existing deployment if possible so the `/exec` URL stays the same.
6. The deployment must execute as the script owner so it can access the bound spreadsheet and Drive. Its access setting must allow the Android client to reach the endpoint. If the deployment requires an interactive Google sign-in, the native HTTP client will need a Google OAuth integration before it can use it.
7. Test the API login and data read before installing the APK.

The bridge keeps `doGet()` untouched, so the existing web interface remains available. It adds `doPost()` for the native client.

## Apps Script URL
The app currently points to the same deployment URL that was already configured in the previous Henkaten Android wrapper. If a new deployment URL is created, update `APPS_SCRIPT_URL` in `app/build.gradle` and rebuild.

## Build APK with GitHub
1. Create a private GitHub repository for this project.
2. Upload the contents of this folder to the repository root (including `.github/workflows`).
3. Open **Actions** and run **Build Henkaten SERVVO Native APK**.
4. When the workflow succeeds, download artifact `Henkaten-SERVVO-Native-Preview-APK`.
5. Extract and install `app-debug.apk` on the Android phone.

## Data and backup notes
- No new database is created. The existing bound Google Sheets and Drive folder remain the source of truth.
- Native backup includes `Sheet1`, `MOM_Weekly`, `Referensi_Prosedur`, `Safety_Data`, and `Data_5R`.
- This initial backup stores the existing Drive URLs; it does not copy photo binaries into the ZIP. The original files remain in Drive.
- Restore overwrites the five listed business sheets. Use only as Admin and create a backup first.
- App needs internet access to communicate with Apps Script.

## Security notes before production rollout
- Use a restricted deployment audience appropriate to the company. Do not expose sensitive business data publicly without an approved access model.
- Existing login logic in the source script compares the current `Users` sheet credentials. Password hashing, login rate limiting, encrypted local token storage, audit logging, and Google Workspace identity integration should be addressed before broad distribution.
