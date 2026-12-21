# Private updater setup

Complete this setup before using the in-app updater with a private repository. While the repository is public, its releases and APK downloads are public too. After the repository is switched to private, GitHub will restrict repository and release access to authorized accounts.

## 1. Create and install a GitHub App

From GitHub, open **Settings → Developer settings → GitHub Apps → New GitHub App**.

- Name: Channel Surfer Updater
- Homepage URL: https://github.com/shadowjuice69/channel-surfer
- Disable webhook delivery if GitHub allows it to be left off.
- Enable **Device Flow** in the app's optional features.
- Under **Repository permissions**, set **Contents** to **Read-only**. Leave other permissions at their defaults.
- Create the app.

GitHub may show a message saying you must generate a private key before installing the app. If so, generate the key and keep the downloaded file somewhere secure. The Android app does **not** use this private key: never put it in the APK, source code, repository, or Actions variables/secrets. The Android app uses the Client ID and the user's device-flow authorization instead.

Open the app's **Install App** tab. Install it on the GitHub account that owns the repository, choosing **Only select repositories** and selecting only `shadowjuice69/channel-surfer`.

## 2. Add the public Client ID to repository Actions variables

Copy the GitHub App's **Client ID** (not the App ID, client secret, or private key).

In `shadowjuice69/channel-surfer`, open **Settings → Secrets and variables → Actions → Variables → New repository variable**.

- Name: `APP_CLIENT_ID`
- Value: paste the GitHub App Client ID

The Android build reads the exact variable name `APP_CLIENT_ID`. The Client ID is public app configuration. Do not add a client secret or private key.

## 3. Existing stable signing secret

The repository already has the `DEBUG_KEYSTORE_BASE64` Actions secret. The build workflow restores this signing key for every build. Keep it private and do not replace it.

## How sign-in and updates work

The app uses GitHub's device authorization flow and requests `offline_access` so GitHub can issue a refresh token. It stores the short-lived access token and rotating refresh token encrypted with Android Keystore. It asks GitHub for the latest repository release, downloads the APK using the signed-in account, and opens Android's installer. Android still requires the user to approve installation; the app cannot silently install updates.

If the refresh token expires or is revoked, sign in again from **App updates**. The app never contains a password, client secret, or private key.
