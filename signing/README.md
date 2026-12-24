# Подпись с версии 1.7.0

Ключ создан 24 декабря 2026, alias `premiumnews`, сертификат `premiumnews-reader-public.pem`. SHA-256:

```
E6:BD:B2:28:2A:58:8A:13:55:D8:58:4B:B4:FB:5A:D8:7F:5C:D1:D4:08:61:BF:05:74:4C:A5:82:8E:C1:B4:43
```

Приватный ключ хранится у владельца и в секретах GitHub Actions. В репозиторий его не добавлять. Без него обновить 1.7.0 и новее нельзя.

---

Ниже: сведения о ключе версий до 1.6.8.

# Подпись релиза

**Статус: оригинальный приватный ключ и его пароль не восстановлены.**

До очистки рабочего пространства использовался PKCS#12-файл `signing.p12`, alias `premiumnews`, и текстовый файл пароля `signing.pass`. Пароль создавался случайным образом. Оба файла отсутствуют в доступной рабочей папке и во всех проверенных сохранённых архивах исходников. Здесь находится только публичный сертификат `premiumnews-release-public.pem`, извлечённый из APK 1.6.8.

Ожидаемый отпечаток SHA-256:
```
3531e830ad5b3f2a44ea4a26b0a32d40934a5d35e985e31b3c2e90013bc0f821
```

Сертификат и APK не позволяют вычислить приватный ключ или пароль. Для установки поверх 1.6.8 требуется резервная копия оригинальной пары. Если она будет найдена, локально поместить файлы рядом с этим README. Не публиковать их в GitHub, не передавать на посторонние сервисы, не выводить пароль в чат или логи.

После восстановления проверить сертификат ключа командой (пароль запросится интерактивно или будет прочитан из локального файла):

```bash
keytool -list -v -keystore signing/signing.p12 -storetype PKCS12 -alias premiumnews -storepass:file signing/signing.pass
```

Если отпечаток совпадает, после штатной сборки неподписанного release APK:

```bash
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT}}"
"${SDK}/build-tools/35.0.0/zipalign" -f -P 16 4 app/build/outputs/apk/release/app-release-unsigned.apk aligned.apk
"${SDK}/build-tools/35.0.0/apksigner" sign --ks signing/signing.p12 --ks-key-alias premiumnews --ks-pass file:signing/signing.pass --key-pass file:signing/signing.pass --v4-signing-enabled false --out PremiumNews-release.apk aligned.apk
"${SDK}/build-tools/35.0.0/apksigner" verify --verbose --print-certs PremiumNews-release.apk
```

Проверить отпечаток с указанным выше, applicationId и versionCode. Без оригинального ключа сохранить текущую установленную версию. Не удалять её ради установки тестовой сборки без резервирования данных и отдельного решения пользователя.
