#!/usr/bin/env bash
# Подписывает APK: bash scripts/sign-apk.sh вход.apk выход.apk
#
# ANDROID_SIGNING — base64 от tar.gz, в котором лежат:
#   old.jks, new.jks  — старый и новый ключи
#   lineage           — подтверждение старым ключом, что новый его заменяет (apksigner rotate)
#   pass              — файл: 1-я строка пароль old.jks, 2-я строка пароль new.jks
# Android 9 и новее проверяет новый ключ и больше не принимает обновления, подписанные только старым.
# Android 5–8 смену ключа не умеет, для него в том же файле остаётся подпись старым ключом.
set -euo pipefail
IN="$1"; OUT="$2"
[ -f "$IN" ] || { echo "::error::Нет файла $IN"; exit 1; }
if [ -z "${ANDROID_SIGNING:-}" ]; then
  # Без ключей выпускать нельзя: такой APK не встанет поверх установленного
  if [ "${GITHUB_REF:-}" = refs/heads/main ] || [ "${GITHUB_REF:-}" = refs/heads/master ] || [[ "${GITHUB_REF:-}" = refs/tags/* ]]; then
    echo "::error::Не задан секрет ANDROID_SIGNING"; exit 1
  fi
  echo "Секрета ANDROID_SIGNING нет, APK остаётся неподписанным"; cp "$IN" "$OUT"; exit 0
fi
BT="$(ls -d "${ANDROID_HOME:-$ANDROID_SDK_ROOT}"/build-tools/* | sort -V | tail -1)"
K="$(mktemp -d)"; trap 'rm -rf "$K"' EXIT
printf %s "$ANDROID_SIGNING" | tr -d '[:space:]' | base64 -d | tar -xz -C "$K"
OLD_PASS="$(sed -n 1p "$K/pass")"; NEW_PASS="$(sed -n 2p "$K/pass")"; export OLD_PASS NEW_PASS
"$BT/apksigner" sign --out "$OUT" \
  --ks "$K/old.jks" --ks-pass env:OLD_PASS \
  --next-signer --ks "$K/new.jks" --ks-pass env:NEW_PASS \
  --lineage "$K/lineage" --rotation-min-sdk-version 28 "$IN"
rm -f "$OUT.idsig"
"$BT/apksigner" verify --min-sdk-version 21 "$OUT" > /dev/null
echo "Подписан: $OUT"
