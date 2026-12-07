Списки правил блокировки рекламы, встроенные в APK.

easylist.txt
  EasyList, версия 202612071811, скачан 7 декабря 2026
  https://easylist.to/easylist/easylist.txt
  Лицензия: CC BY-SA 3.0 — https://easylist.to/pages/licence.html

adguard-russian.txt
  AdGuard Russian filter, версия 2.1.10.8, скачан 7 декабря 2026
  https://filters.adtidy.org/extension/ublock/filters/1.txt
  Лицензия: CC BY-SA 4.0 — https://github.com/AdguardTeam/Filters

Правила хранятся как есть, приложение их не изменяет. Разбор — AdBlockEngine.kt:
поддерживаются `||домен^`, `||домен/путь`, `@@`-исключения, `$third-party`, `$important`,
`$all`, `домен##селектор`, `##селектор` и `#@#селектор`; остальное пропускается.
