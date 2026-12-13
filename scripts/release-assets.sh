#!/usr/bin/env bash
# Печатает файлы выпуска с красивыми названиями: "путь#Название" (так их понимает gh release create).
# Имена самих файлов не меняются — по ним приложение находит обновление.
set -euo pipefail
for f in "$1"/*; do
  n="$(basename "$f")"
  case "$n" in
    AdultAristocrat-android.apk)        l="Adult Aristocrat (Android и Android TV)" ;;
    AA-Uploader.apk)                    l="AA Загрузчик (Android, для разработчика)" ;;
    *-win10-11-setup.exe)               l="Adult Aristocrat (Windows 10/11)" ;;
    *-win7-setup.exe)                   l="Adult Aristocrat (Windows 7/8.1)" ;;
    *-windows-portable-win7.zip)        l="Adult Aristocrat (Windows 7 и новее, без установки)" ;;
    *.deb)                              l="Adult Aristocrat (Linux DEB — Ubuntu, Mint, Debian)" ;;
    *.rpm)                              l="Adult Aristocrat (Linux RPM — Fedora, openSUSE)" ;;
    *-linux-x64.tar.gz)                 l="Adult Aristocrat (Linux, без установки)" ;;
    *)                                  l="$n" ;;
  esac
  printf '%s#%s\n' "$f" "$l"
done
