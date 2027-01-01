#!/usr/bin/env bash
# Шифрует папку для передачи между заданиями сборки: seal.sh pack папка файл.enc | seal.sh unpack файл.enc папка
# Пароль — в SEAL_KEY. Нет пароля — файл не создаётся.
set -euo pipefail
[ -n "${SEAL_KEY:-}" ] || { echo "SEAL_KEY не задан, приватные файлы не передаём"; exit 0; }
case "$1" in
  pack)   tar -cf - -C "$2" . | openssl enc -aes-256-cbc -pbkdf2 -salt -pass env:SEAL_KEY -out "$3" ;;
  unpack) mkdir -p "$3"; openssl enc -d -aes-256-cbc -pbkdf2 -pass env:SEAL_KEY -in "$2" | tar -xf - -C "$3" ;;
esac
