# Building on the phone (Termux + proot Ubuntu)

Phone-only settings do NOT belong in this repo (CI would break on them). Put them in the user-level
`~/.gradle/gradle.properties` inside proot:

    android.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2
    org.gradle.daemon=false
    org.gradle.workers.max=2
    org.gradle.jvmargs=-Xmx2g -XX:MaxMetaspaceSize=768m

Then, inside proot (ANDROID_HOME must be set, e.g. /home/siavash/Android/Sdk):

    git pull
    gradle :planner:runTests          # pure Kotlin tests, no Android needed
    gradle :app:assembleDebug         # APK: app/build/outputs/apk/debug/

The CI workflow builds the same APK on GitHub (Actions -> latest run -> Artifacts -> app-debug),
which is the fallback when the phone build is not possible.
