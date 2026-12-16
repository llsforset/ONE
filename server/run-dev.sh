#!/usr/bin/env bash
# 本地开发启动：加载 .env 后 bootRun
set -euo pipefail
cd "$(dirname "$0")"

if [ -f .env ]; then
    set -a
    source .env
    set +a
fi

if [ -z "${JAVA_HOME:-}" ]; then
    export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
fi

# 本地开发与冒烟测试需要自助注册接口（生产默认关闭）
export APP_ALLOW_REGISTER="${APP_ALLOW_REGISTER:-true}"

exec ./gradlew bootRun
