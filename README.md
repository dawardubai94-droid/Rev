# PulseWidget

An Android read-only market dashboard for NIFTY 50 using the official Angel One SmartAPI:

- NIFTY live quote and one-minute candlesticks
- NIFTY option Greeks/chain for an expiry entered by the user
- Automatic market-data refresh while the app is open

## Build

The GitHub Actions workflow builds `app/build/outputs/apk/debug/app-debug.apk` and uploads it as the `pulse-widget-apk` artifact. The Android project is in this repository; `source.zip` is not required.

## Connect to Angel One

The app requires an Angel One SmartAPI key and the account's client code, trading PIN, and current TOTP code. Enter them on the sign-in screen. They are used in memory for that app session and are not saved in the repository or app preferences. Sign out to discard the session token.

For the option chain, enter a valid NIFTY expiry in `DDMMMYYYY` format (for example, `30DEC2026`). Check Angel One for the current expiry date. The app displays data returned by SmartAPI; availability, entitlements, API limits, and latency are controlled by Angel One.

The dashboard is read-only and does not place orders. Market data is for informational use, not investment advice.