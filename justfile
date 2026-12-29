# Build the debug APK
build:
    cd android-app && ./gradlew assembleDebug

# Build and install debug APK onto a connected device
install:
    cd android-app && ./gradlew installDebug

# Launch HomeSleep debug build on connected device
launch:
    adb shell am start -n io.github.freezemanny.homesleep.debug/com.best.deskclock.DeskClock

# Tail live logcat for HomeSleep debug build
logs:
    adb logcat --pid=$(adb shell pidof -s io.github.freezemanny.homesleep.debug)

# Run Android JVM unit tests
test-android:
    cd android-app && ./gradlew testDebugUnitTest

# Run Home Assistant integration unit tests
test-ha:
    python3 -m unittest discover -s tests -v
