FROM mcr.microsoft.com/devcontainers/base:bookworm

# https://developer.android.com/studio#command-line-tools-only (any recent build works)
ARG CMDLINE_TOOLS_BUILD=13114758

# ── System deps ──────────────────────────────────────────────────────────────
RUN apt-get update && apt-get install -y --no-install-recommends \
        curl git unzip xz-utils zip wget file \
    && rm -rf /var/lib/apt/lists/*

# ── Temurin JDK 21 (Adoptium apt repo, Debian bookworm) ──────────────────────
RUN wget -qO- https://packages.adoptium.net/artifactory/api/gpg/key/public \
        | gpg --dearmor -o /etc/apt/keyrings/adoptium.gpg \
    && echo "deb [signed-by=/etc/apt/keyrings/adoptium.gpg] https://packages.adoptium.net/artifactory/deb bookworm main" \
        > /etc/apt/sources.list.d/adoptium.list \
    && apt-get update && apt-get install -y --no-install-recommends temurin-21-jdk \
    && rm -rf /var/lib/apt/lists/* \
    && ln -s /usr/lib/jvm/temurin-21-jdk-* /usr/lib/jvm/default-jdk

ENV JAVA_HOME=/usr/lib/jvm/default-jdk \
    ANDROID_HOME=/opt/android-sdk \
    ANDROID_SDK_ROOT=/opt/android-sdk
ENV PATH=$PATH:$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools

# ── Android cmdline-tools ─────────────────────────────────────────────────────
RUN mkdir -p $ANDROID_HOME/cmdline-tools \
    && wget -q https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_BUILD}_latest.zip \
            -O /tmp/cmdline-tools.zip \
    && unzip -q /tmp/cmdline-tools.zip -d /tmp/cmdline-tools-tmp \
    && mv /tmp/cmdline-tools-tmp/cmdline-tools $ANDROID_HOME/cmdline-tools/latest \
    && rm -rf /tmp/cmdline-tools.zip /tmp/cmdline-tools-tmp

# ── Android SDK ──────────────────────────────────────────────────────────────
# Single version knobs: bump these when updating compileSdk/AGP, rebuild, done.
ARG ANDROID_COMPILE_SDK=37.0
ARG ANDROID_BUILD_TOOLS=36.0.0
RUN set -e; \
    yes | sdkmanager --licenses > /dev/null 2>&1 || true; \
    sdkmanager \
        "platform-tools" \
        "platforms;android-${ANDROID_COMPILE_SDK}" \
        "build-tools;${ANDROID_BUILD_TOOLS}"

RUN chown -R vscode:vscode $ANDROID_HOME

# Login shells (e.g. via the sshd feature) reset PATH in /etc/profile —
# re-export the toolchain there as well
RUN printf '%s\n' \
        'export JAVA_HOME=/usr/lib/jvm/default-jdk' \
        'export ANDROID_HOME=/opt/android-sdk' \
        'export ANDROID_SDK_ROOT=/opt/android-sdk' \
        'export PATH=$PATH:$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools' \
        > /etc/profile.d/90-android.sh
