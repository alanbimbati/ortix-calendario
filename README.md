# Ortix Calendario

Calendario Android in italiano, con l'aspetto e i gesti di Google Calendar e i dati solo in locale.
Nessun account, nessun servizio Google, nessun sito contattato: il permesso di rete serve solo a chiedere lo stato a Syncthing sullo stesso telefono. Più dispositivi si allineano con una cartella di
[Syncthing](https://syncthing.net): ogni evento è un file `.ics`.

Al primo avvio propone di importare gli eventi di Google Calendar, dai calendari del telefono o dal file esportato. A scelta mostra 13 mesi da 28 giorni
e gli anni contati secondo Fomenko; gli eventi restano salvati con le date normali.

"Ortix Calendario" è un nome provvisorio. Il progetto non è legato a Google.

## Licenza

La licenza non è ancora stata scelta: il codice è pubblico per trasparenza, tutti i diritti restano riservati. App originale, non un fork.
Usa librerie di terze parti con licenza Apache 2.0.

## English

Ortix Calendario is an Android calendar with no account and no cloud: every event is an `.ics` file in a folder you choose,
optionally synced with Syncthing. Original app, not a fork, not affiliated with Google. Italian interface, tested on an emulator only.
No license has been chosen yet: all rights reserved. Third-party libraries are Apache 2.0
([lib-recur](https://github.com/dmfs/lib-recur) by Marten Gajda, AndroidX, Kotlin).

## Compilare

```sh
./gradlew :app:assembleDebug
./gradlew :core:test                                                      # ripetizioni, unione, conflitti
ORTIX_SYNCTHING=1 ./gradlew :core:test --tests '*RealSyncthing*'           # due istanze vere di Syncthing, isolate
./gradlew :app:assembleRelease && tools/senza-google.sh                   # APK firmato e controllo dell'assenza di Google
```

Servono JDK 17 e l'SDK Android 37.2. La release è firmata se esiste `~/.android/ortix-calendario-release.properties`
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`); la chiave non è nel repo.

## Struttura

| Parte | Contenuto |
|---|---|
| `core` | Kotlin puro: formato, ripetizioni, unione, motore di sincronizzazione, festività |
| `app/data` | Indice SQLite, cartella (Storage Access Framework), impostazioni |
| `app/notify` | Promemoria |
| `app/ui` | Interfaccia Compose |
| `app/widget` | Widget Agenda e Mese |

## Crediti

[lib-recur](https://github.com/dmfs/lib-recur) di Marten Gajda (Apache-2.0) per le `RRULE`; Kotlin e AndroidX (Apache-2.0).
