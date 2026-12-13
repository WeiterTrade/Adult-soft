#!/usr/bin/env bash
# Скачивает портативный VLC 3.0 (64-бит) и кладёт libvlc + плагины в ресурсы приложения.
# VLC 3.0 работает на Windows 7, 8, 10, 11.
set -euo pipefail
VER="${VLC_VERSION:-3.0.21}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/composeApp/desktopResources/windows/vlc"
TMP="$(mktemp -d)"
curl -fL --retry 3 "https://download.videolan.org/pub/videolan/vlc/$VER/win64/vlc-$VER-win64.zip" -o "$TMP/vlc.zip"
# Распаковка: на новых образах Windows-раннеров нет unzip, поэтому пробуем по очереди
winpath() { if command -v cygpath >/dev/null 2>&1; then cygpath -w "$1"; else echo "$1"; fi; }
if command -v unzip >/dev/null 2>&1; then
  unzip -q "$TMP/vlc.zip" -d "$TMP"
elif command -v 7z >/dev/null 2>&1; then
  7z x -y -bd "-o$(winpath "$TMP")" "$(winpath "$TMP/vlc.zip")" >/dev/null
elif command -v powershell >/dev/null 2>&1; then
  powershell -NoProfile -Command "Expand-Archive -LiteralPath '$(winpath "$TMP/vlc.zip")' -DestinationPath '$(winpath "$TMP")' -Force"
else
  python -c "import zipfile,sys; zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])" "$TMP/vlc.zip" "$TMP"
fi
test -f "$TMP/vlc-$VER/libvlc.dll" || { echo "VLC не распаковался"; ls -la "$TMP"; exit 1; }
rm -rf "$OUT"
mkdir -p "$OUT"
cp "$TMP/vlc-$VER/libvlc.dll" "$TMP/vlc-$VER/libvlccore.dll" "$OUT/"
cp -r "$TMP/vlc-$VER/plugins" "$OUT/"
# Убираем лишнее (интерфейсы, визуализации, Lua) — меньше размер
rm -rf "$OUT/plugins/gui" "$OUT/plugins/visualization" "$OUT/plugins/lua" "$OUT/plugins/video_splitter" || true
du -sh "$OUT"
