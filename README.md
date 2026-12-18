<p align="center">
  <img src="miaoji/app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp" width="88" alt="Miaoji">
</p>

# Miaoji · 喵计

**English** · [简体中文](README.zh-CN.md)

Miaoji is a personal finance app for Android built with Kotlin and Jetpack Compose. Record a purchase from a floating shortcut, check how much of your monthly budget is left, or import past transactions from WeChat Pay. Your records stay on your device.

The app interface is currently in Simplified Chinese. Miaoji requires Android 7.0 (API 24) or later.

## What you can do

- **Keep separate ledgers.** Track everyday expenses and a trip in different ledgers. Search entries by category and add notes as you go.
- **Review spending.** Compare daily, weekly, monthly and yearly totals. Filter by category to see your daily average and highest spending day.
- **Capture payments.** Enter transactions manually or enable automatic recording for supported payment screens and notifications.
- **Bring in past transactions.** Preview CSV or XLSX files before importing. Miaoji skips matches and likely duplicates, so check the skipped rows if you made similar payments close together.
- **Move to another phone.** Create a password-protected `.miaoji` backup and preview the merge before restoring.

## Privacy and permissions

Manual entry works without notification access, accessibility services or the floating shortcut. Automatic recording can use notification content and on-screen payment details. The floating shortcut requires permission to display over other apps.

**Hiding amounts only changes the display.** CSV and Excel exports are unencrypted and include entries from every ledger. Use an encrypted backup for migration and keep the password safe. A lost password cannot be recovered.

## Run from source

1. Install Android Studio, Android SDK Platform 37 and Build Tools 36.0.0. The development environment uses Android Studio’s bundled JBR 25.
2. Open the [miaoji](miaoji/) directory in Android Studio and let Gradle sync.
3. Select the `app` configuration and run it on an emulator or test device.

To run the Android unit tests from the repository root in PowerShell, use the included Gradle wrapper.

```powershell
cd .\miaoji
.\gradlew.bat :app:testDebugUnitTest
```

The [Windows test script](运行测试.bat) also runs the Robolectric UI suite. It requires Python 3.11 or later and uses cached dependencies by default. For the first run, open PowerShell at the repository root and allow Gradle to download dependencies.

```powershell
$env:MIAOJI_ONLINE = '1'
.\运行测试.bat
Remove-Item Env:MIAOJI_ONLINE
```

## Further reading

The following guides are in Chinese.

[Import and backup](docs/账单导入和备份.md) · [Development](docs/开发指南.md) · [Tests](tests/README.md) · [Changelog](CHANGELOG.md)
