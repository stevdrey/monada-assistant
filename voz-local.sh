#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")"
mkdir -p .models
model=vosk-model-small-es-0.42
archive=.models/es.zip
digest=09b239888f633ef2f0b4e09736e3d9936acfd810bc65d53fad45261762c6511f
if [[ ! -f "$archive" ]]; then
    temp=$(mktemp .models/model.XXXXXXXX)
    curl --fail --show-error --location --proto '=https' --retry 2 \
        "https://alphacephei.com/vosk/models/$model.zip" -o "$temp"
    printf '%s  %s\n' "$digest" "$temp" | sha256sum --check
    mv -- "$temp" "$archive"
fi
printf '%s  %s\n' "$digest" "$archive" | sha256sum --check
unzip -q -o "$archive" -d .models
printf 'Voz local disponible en .models/%s\n' "$model"
