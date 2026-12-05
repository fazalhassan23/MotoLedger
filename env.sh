# Source from repo root: . ./env.sh  (local toolchain installed under .toolchain/, not committed)
export JAVA_HOME="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" && pwd)/.toolchain/jdk-17.0.21.1+2/Contents/Home"
export ANDROID_HOME="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" && pwd)/.toolchain/android-sdk"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/build-tools/34.0.0:$PATH"
