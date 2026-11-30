#!/bin/bash

REPOSITORY="$HOME/scholarship-deploy"
INCOMING_DIR="$(cd "$(dirname "$0")" && pwd)"
LAST_GOOD_DIR="$REPOSITORY/.last-good"
LAST_GOOD_NAME_FILE="$LAST_GOOD_DIR/jar-name"
PID_FILE="$REPOSITORY/application.pid"

if ! cd "$REPOSITORY"; then
    echo "> Error: 배포 디렉터리 $REPOSITORY 에 접근할 수 없습니다."
    exit 1
fi

if [ "$#" -ne 1 ] || [ -z "$1" ]; then
    echo "> Error: 배포할 JAR 파일 이름이 파라미터로 전달되지 않았습니다."
    exit 1
fi

case "$1" in
    */*|.|..)
        echo "> Error: JAR 파일 이름만 전달해야 합니다."
        exit 1
        ;;
esac

JAR_NAME="$INCOMING_DIR/$1"
echo "> 새로 배포할 JAR 파일: $JAR_NAME"

if [ ! -f "$JAR_NAME" ]; then
    echo "> Error: $JAR_NAME 파일을 찾을 수 없습니다. 배포를 중단합니다."
    exit 1
fi

# 환경변수 파일 확인 및 로드 (기존 프로세스 종료 전 사전 검증)
if [ -f "$REPOSITORY/.env" ]; then
    set -a
    source "$REPOSITORY/.env"
    ENV_LOAD_STATUS=$?
    set +a
    if [ "$ENV_LOAD_STATUS" -ne 0 ]; then
        echo "> Error: $REPOSITORY/.env 파일 로드에 실패했습니다. 배포를 중단합니다."
        exit 1
    fi
else
    echo "> Error: $REPOSITORY/.env 파일을 찾을 수 없습니다. 배포를 중단합니다."
    exit 1
fi

REQUIRED_PROD_ENV_VARS=(DB_URL DB_USERNAME DB_PASSWORD JWT_SECRET CORS_ALLOWED_ORIGINS)
MISSING_PROD_ENV_VARS=()
for env_var in "${REQUIRED_PROD_ENV_VARS[@]}"; do
    env_value="${!env_var-}"
    if [ -z "${env_value//[[:space:]]/}" ]; then
        MISSING_PROD_ENV_VARS+=("$env_var")
    fi
done

if [ "${#MISSING_PROD_ENV_VARS[@]}" -gt 0 ]; then
    echo "> Error: 필수 prod 환경변수가 비어 있거나 누락되었습니다: ${MISSING_PROD_ENV_VARS[*]}"
    echo "> .env 파일을 확인한 뒤 다시 배포해 주세요."
    exit 1
fi

is_port_8080_free() {
    if ( : > /dev/tcp/127.0.0.1/8080 ) 2>/dev/null; then
        return 1
    fi
    return 0
}

wait_for_process_and_port() {
    local pid="$1"
    local wait_seconds="$2"
    local attempt

    for ((attempt = 1; attempt <= wait_seconds; attempt++)); do
        if ! kill -0 "$pid" 2>/dev/null && is_port_8080_free; then
            return 0
        fi
        sleep 1
    done
    return 1
}

stop_application() {
    local pid="$1"
    local label="$2"

    if kill -0 "$pid" 2>/dev/null; then
        echo "> $label 프로세스($pid)에 kill -15 전송"
        if ! kill -15 "$pid" 2>/dev/null && kill -0 "$pid" 2>/dev/null; then
            echo "> Error: $label 프로세스($pid)에 종료 신호를 보낼 수 없습니다."
            return 1
        fi
    fi

    if wait_for_process_and_port "$pid" 20; then
        echo "> ✅ $label 프로세스가 종료되고 8080 포트가 해제되었습니다."
        return 0
    fi

    if kill -0 "$pid" 2>/dev/null; then
        echo "> ⚠️ $label 프로세스가 20초 내 정상 종료되지 않아 kill -9 전송"
        if ! kill -9 "$pid" 2>/dev/null && kill -0 "$pid" 2>/dev/null; then
            echo "> Error: $label 프로세스를 강제 종료할 수 없습니다."
            return 1
        fi
    fi

    if wait_for_process_and_port "$pid" 5; then
        echo "> ✅ $label 프로세스 종료 및 8080 포트 해제 확인"
        return 0
    fi

    echo "> Error: $label 프로세스 종료 후에도 8080 포트가 해제되지 않았습니다."
    return 1
}

save_last_good_jar() {
    local source_jar="$1"
    local jar_file_name="$2"
    local backup_file_name
    local jar_temp="$LAST_GOOD_DIR/.jar.tmp.$$"
    local name_temp="$LAST_GOOD_DIR/.jar-name.tmp.$$"

    backup_file_name="$(date +%s%N)-$$-$jar_file_name"
    if ! mkdir -p "$LAST_GOOD_DIR"; then
        echo "> Error: 정상 JAR 백업 디렉터리를 만들 수 없습니다."
        return 1
    fi
    if ! cp "$source_jar" "$jar_temp" || ! mv "$jar_temp" "$LAST_GOOD_DIR/$backup_file_name"; then
        echo "> Error: 정상 JAR 백업에 실패했습니다."
        rm -f "$jar_temp"
        return 1
    fi
    if ! printf '%s\n' "$backup_file_name" > "$name_temp" || ! mv "$name_temp" "$LAST_GOOD_NAME_FILE"; then
        echo "> Error: 정상 JAR 정보를 기록하지 못했습니다."
        rm -f "$name_temp"
        return 1
    fi
    return 0
}

read_last_good_jar() {
    PREVIOUS_JAR_NAME=""
    PREVIOUS_JAR=""

    if [ -f "$LAST_GOOD_NAME_FILE" ]; then
        IFS= read -r PREVIOUS_JAR_NAME < "$LAST_GOOD_NAME_FILE"
        case "$PREVIOUS_JAR_NAME" in
            ""|*/*|.|..)
                echo "> Warning: 이전 정상 JAR 정보가 유효하지 않습니다."
                PREVIOUS_JAR_NAME=""
                ;;
            *)
                PREVIOUS_JAR="$LAST_GOOD_DIR/$PREVIOUS_JAR_NAME"
                if [ ! -f "$PREVIOUS_JAR" ]; then
                    echo "> Warning: 기록된 이전 정상 JAR를 찾을 수 없습니다: $PREVIOUS_JAR"
                    PREVIOUS_JAR_NAME=""
                    PREVIOUS_JAR=""
                fi
                ;;
        esac
    fi
}

find_current_pid() {
    local candidate=""
    local process_args=""

    if [ -f "$PID_FILE" ]; then
        IFS= read -r candidate < "$PID_FILE"
        case "$candidate" in
            ""|*[!0-9]*) candidate="" ;;
        esac
        if [ -n "$candidate" ] && kill -0 "$candidate" 2>/dev/null; then
            process_args="$(ps -p "$candidate" -o args= 2>/dev/null)"
            case "$process_args" in
                *java*"-jar"*"$REPOSITORY"*) CURRENT_PID="$candidate"; return 0 ;;
            esac
        fi
    fi

    CURRENT_PID="$(pgrep -fo "java .*-jar.*$REPOSITORY" 2>/dev/null || true)"
}

capture_running_jar() {
    local pid="$1"
    local jar_path=""
    local index
    local process_args=()

    if [ -r "/proc/$pid/cmdline" ]; then
        mapfile -d '' -t process_args < "/proc/$pid/cmdline"
        for ((index = 0; index < ${#process_args[@]} - 1; index++)); do
            if [ "${process_args[$index]}" = "-jar" ]; then
                jar_path="${process_args[$((index + 1))]}"
                break
            fi
        done
    fi

    if [ -n "$jar_path" ] && [ -f "$jar_path" ]; then
        local jar_file_name
        jar_file_name="$(basename "$jar_path")"
        echo "> 기존 실행 JAR를 롤백용으로 보존합니다: $jar_path"
        save_last_good_jar "$jar_path" "$jar_file_name"
        return $?
    fi

    echo "> Warning: 실행 중인 프로세스의 JAR를 찾지 못해 이전 버전을 보존할 수 없습니다."
    return 1
}

wait_for_health() {
    local pid="$1"
    local label="$2"
    local retry_count
    local response_code

    echo "> $label 기동 대기 및 헬스 체크 시작..."
    for retry_count in {1..6}; do
        response_code="$(curl -s -o /dev/null -w "%{http_code}" --max-time 5 http://localhost:8080/actuator/health || true)"
        if [ "$response_code" = "200" ]; then
            echo "> ✅ $label 헬스 체크 성공 (PID: $pid)"
            return 0
        fi

        if ! kill -0 "$pid" 2>/dev/null; then
            echo "> ❌ $label 프로세스가 기동 중 종료되었습니다."
            return 1
        fi

        echo "> $label 준비 대기 중 (상태 코드: $response_code, $retry_count/6)"
        sleep 10
    done
    echo "> ❌ $label 헬스 체크 실패 (최대 재시도 초과)"
    return 1
}

cleanup_previous_deployments() {
    local latest_backup_name=""
    local cleanup_status=0

    if [ -f "$LAST_GOOD_NAME_FILE" ]; then
        IFS= read -r latest_backup_name < "$LAST_GOOD_NAME_FILE"
    fi

    if [ -z "$latest_backup_name" ] || [ "$latest_backup_name" = "jar-name" ] || [[ "$latest_backup_name" == */* ]]; then
        echo "> Warning: 최신 정상 JAR 백업을 확인할 수 없어 이전 JAR 정리를 건너뜁니다."
    elif ! find "$LAST_GOOD_DIR" -maxdepth 1 -type f -name '*.jar' ! -name "$latest_backup_name" -delete; then
        echo "> Warning: 이전 정상 JAR 백업 정리에 실패했습니다."
    fi

    if [ -d "$REPOSITORY/incoming" ]; then
        if ! find "$REPOSITORY/incoming" -mindepth 1 -maxdepth 1 -type d ! -path "$INCOMING_DIR" -exec rm -rf -- {} +; then
            echo "> Warning: 이전 배포 디렉터리 정리에 실패했습니다."
            cleanup_status=1
        fi
    fi

    return "$cleanup_status"
}

read_last_good_jar
find_current_pid

if [ -n "$CURRENT_PID" ]; then
    if [ -z "$PREVIOUS_JAR" ]; then
        if ! capture_running_jar "$CURRENT_PID"; then
            echo "> Error: 기존 실행 JAR를 보존하지 못해 배포를 중단합니다."
            exit 1
        fi
        read_last_good_jar
    fi

    echo "> 기존 애플리케이션 종료 시작 (PID: $CURRENT_PID)"
    if ! stop_application "$CURRENT_PID" "기존 애플리케이션"; then
        exit 1
    fi
    rm -f "$PID_FILE"
else
    echo "> 현재 구동 중인 애플리케이션이 없습니다."
fi

if ! is_port_8080_free; then
    echo "> Error: 8080 포트가 사용 중이므로 새 애플리케이션을 시작할 수 없습니다."
    exit 1
fi

echo "> 새 애플리케이션 배포 시작: $JAR_NAME"
nohup java -Dspring.profiles.active=prod -jar "$JAR_NAME" > "$REPOSITORY/nohup.out" 2>&1 &
NEW_PID=$!

if wait_for_health "$NEW_PID" "새 애플리케이션"; then
    if printf '%s\n' "$NEW_PID" > "$PID_FILE"; then
        if save_last_good_jar "$JAR_NAME" "$1"; then
            echo "> ✅ 배포 완료 및 정상 JAR 정보 기록: $1"
            cleanup_previous_deployments || true
            exit 0
        fi
        echo "> Error: 정상 JAR 정보를 저장하지 못해 배포를 실패 처리합니다."
        rm -f "$PID_FILE"
    else
        echo "> Error: 새 애플리케이션 PID를 기록하지 못했습니다."
    fi
fi

echo "> ❌ Error: 새 애플리케이션 헬스 체크 실패. 최근 로그:"
tail -n 20 "$REPOSITORY/nohup.out" || true

if ! stop_application "$NEW_PID" "실패한 새 애플리케이션"; then
    echo "> Error: 새 프로세스 종료 또는 8080 포트 해제에 실패했습니다."
    exit 1
fi

if [ -n "$PREVIOUS_JAR" ] && [ -f "$PREVIOUS_JAR" ]; then
    echo "> 롤백 시작: $PREVIOUS_JAR"
    nohup java -Dspring.profiles.active=prod -jar "$PREVIOUS_JAR" > "$REPOSITORY/nohup.out" 2>&1 &
    ROLLBACK_PID=$!

    if wait_for_health "$ROLLBACK_PID" "롤백 애플리케이션"; then
        if printf '%s\n' "$ROLLBACK_PID" > "$PID_FILE"; then
            echo "> ✅ 롤백 성공. 이전 정상 버전이 복구되었습니다."
        else
            echo "> ❌ 롤백 애플리케이션 PID 기록에 실패했습니다."
        fi
    else
        echo "> ❌ 롤백 실패. 최근 로그:"
        tail -n 20 "$REPOSITORY/nohup.out" || true
        stop_application "$ROLLBACK_PID" "실패한 롤백 애플리케이션" || true
    fi
else
    echo "> 이전 정상 JAR가 없어 롤백을 생략합니다 (최초 배포)."
fi

# 실패한 새 버전은 롤백 성공 여부와 무관하게 Actions에 실패를 반환합니다.
exit 1
