# Type-check the screens without an Android SDK

`tools/check-app.sh` compiles everything under `app/src/main/java` on any machine with a JDK. It uses the real
Compose compiler, the desktop build of the same Compose release and the Android 15 framework classes from Maven
Central. The few `androidx.activity`, `core`, `lifecycle` and `work` types the app uses are declared in `stubs/`.

A pass means the code compiles. It doesn't show that a screen looks right or works on a phone, and it doesn't build
an APK. Use `:app:assembleDebug` (needs `-PwithApp=true` and SDK platform 35) and a device for that.

If a new `androidx` call is reported as unresolved, add its real signature to `stubs/`. Never change app code to suit
a stub.
