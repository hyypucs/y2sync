#!/usr/bin/env bash
#
# y2sync - Android Build & Install Script
# Usage: ./build.sh [debug|release] [--install] [--clean]
#

set -eo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

BUILD_TYPE="debug"
DO_INSTALL=false
DO_CLEAN=false

for arg in "$@"; do
    case "$arg" in
        debug|Debug)
            BUILD_TYPE="debug"
            ;;
        release|Release)
            BUILD_TYPE="release"
            ;;
        --install|-i)
            DO_INSTALL=true
            ;;
        --clean|-c)
            DO_CLEAN=true
            ;;
        --help|-h)
            echo "Usage: ./build.sh [debug|release] [--install] [--clean]"
            echo ""
            echo "Options:"
            echo "  debug|release  Specify build type (default: debug)"
            echo "  --install, -i  Install APK to connected Android device via adb"
            echo "  --clean, -c    Clean build artifacts before building"
            echo "  --help, -h     Show this help message"
            exit 0
            ;;
        *)
            echo "Unknown argument: $arg"
            echo "Use ./build.sh --help for usage."
            exit 1
            ;;
    esac
done

echo "=========================================="
echo " [y2sync] Android Build Script"
echo " Build Type : $BUILD_TYPE"
echo " Auto Install: $DO_INSTALL"
echo "=========================================="

# 1. Android SDK & Java Environment Check
if [ -z "$ANDROID_HOME" ]; then
    if [ -d "$HOME/Library/Android/sdk" ]; then
        export ANDROID_HOME="$HOME/Library/Android/sdk"
        echo "Auto-detected ANDROID_HOME: $ANDROID_HOME"
    fi
fi

if [ -z "$JAVA_HOME" ]; then
    if [ -d "/Applications/Android Studio.app/Contents/jbr/Contents/Home" ]; then
        export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
        echo "Auto-detected JAVA_HOME: $JAVA_HOME"
    elif [ -d "/opt/homebrew/opt/openjdk@21" ]; then
        export JAVA_HOME="/opt/homebrew/opt/openjdk@21"
        echo "Auto-detected JAVA_HOME: $JAVA_HOME"
    fi
fi

# Ensure local.properties exists for SDK path
if [ ! -f "local.properties" ] && [ -n "$ANDROID_HOME" ]; then
    echo "Creating local.properties with sdk.dir=$ANDROID_HOME"
    echo "sdk.dir=$ANDROID_HOME" > local.properties
fi

# 2. On-demand Gradle Wrapper Download (GitHub 저장소 바이너리 배제)
GRADLE_WRAPPER_DIR="gradle/wrapper"
GRADLE_WRAPPER_JAR="$GRADLE_WRAPPER_DIR/gradle-wrapper.jar"
GRADLE_VERSION="8.10.2"

if [ ! -f "$GRADLE_WRAPPER_JAR" ]; then
    echo "Downloading gradle-wrapper.jar on-demand (keeps git repo minimal)..."
    mkdir -p "$GRADLE_WRAPPER_DIR"
    WRAPPER_JAR_URL="https://raw.githubusercontent.com/gradle/gradle/v$GRADLE_VERSION/gradle/wrapper/gradle-wrapper.jar"
    
    if command -v curl &> /dev/null; then
        curl -sSL -o "$GRADLE_WRAPPER_JAR" "$WRAPPER_JAR_URL" || \
        curl -sSL -o "$GRADLE_WRAPPER_JAR" "https://repo.gradle.org/artifactory/libs-releases/org/gradle/gradle-wrapper/$GRADLE_VERSION/gradle-wrapper-$GRADLE_VERSION.jar"
    elif command -v wget &> /dev/null; then
        wget -q -O "$GRADLE_WRAPPER_JAR" "$WRAPPER_JAR_URL"
    else
        echo "Error: curl or wget is required to download Gradle wrapper."
        exit 1
    fi
    echo "Gradle wrapper downloaded successfully."
fi

chmod +x ./gradlew

# 3. Clean if requested
if [ "$DO_CLEAN" = true ]; then
    echo "Cleaning build directory..."
    ./gradlew clean
fi

# 4. Execute Build
if [ "$BUILD_TYPE" = "release" ]; then
    echo "Building Release APK..."
    ./gradlew assembleRelease
    APK_PATH="app/build/outputs/apk/release/app-release-unsigned.apk"
    if [ ! -f "$APK_PATH" ]; then
        APK_PATH="app/build/outputs/apk/release/app-release.apk"
    fi
else
    echo "Building Debug APK..."
    ./gradlew assembleDebug
    APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
fi

if [ -f "$APK_PATH" ]; then
    echo "Build SUCCESS: $APK_PATH"
else
    echo "Build completed, checking APK in build outputs..."
    FOUND_APK=$(find app/build/outputs/apk -name "*.apk" | head -n 1 || true)
    if [ -n "$FOUND_APK" ]; then
        APK_PATH="$FOUND_APK"
        echo "Found APK: $APK_PATH"
    else
        echo "Warning: APK file not found at expected path."
    fi
fi

# 5. Optional Device Installation via ADB
if [ "$DO_INSTALL" = true ]; then
    echo "=========================================="
    echo " Installing APK to connected device..."
    echo "=========================================="
    
    ADB_BIN="adb"
    if ! command -v adb &> /dev/null; then
        if [ -n "$ANDROID_HOME" ] && [ -f "$ANDROID_HOME/platform-tools/adb" ]; then
            ADB_BIN="$ANDROID_HOME/platform-tools/adb"
        fi
    fi

    if ! command -v "$ADB_BIN" &> /dev/null && [ ! -f "$ADB_BIN" ]; then
        echo "Error: adb command not found. Make sure Android SDK platform-tools are in your PATH."
        exit 1
    fi

    DEVICES=$("$ADB_BIN" devices | grep -v "List of devices" | grep "device$" || true)
    if [ -z "$DEVICES" ]; then
        echo "Error: No connected Android device or emulator found."
        echo "Run '$ADB_BIN devices' to check connected devices."
        exit 1
    fi

    echo "Found device: $(echo "$DEVICES" | head -n 1 | awk '{print $1}')"
    "$ADB_BIN" install -r "$APK_PATH"
    echo "Successfully installed y2sync to device!"
fi

echo "All tasks finished successfully."
