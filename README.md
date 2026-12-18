# AutoTap

Android (Kotlin) app that performs swipes and scheduled taps via an Accessibility Service,
and shows periodic screenshots in a floating overlay, all while the app UI is closed.

## Release
    git tag v1.0 && git push origin v1.0
GitHub Actions builds the APK and attaches `AutoTap.apk` to the Release.

## Setup on the phone (Android 11+)
1. Install AutoTap.apk.
2. Android 13+: Settings > Apps > AutoTap > ⋮ > "Allow restricted settings".
3. Settings > Accessibility > AutoTap > turn on.
"# mobile-remote" 
