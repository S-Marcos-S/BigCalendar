# Arquitetura do Projeto Big Calendar

Este documento descreve a arquitetura completa do **Big Calendar**, detalhando seus módulos, fluxos de dados, persistência local, segurança/criptografia, motor de recorrência, notificações/rollover e o ecossistema de sincronização com Google Agenda, Google Drive e Desktop.

---

## 1. Visão Geral dos Módulos

O projeto é estruturado em três módulos Gradle definidos em `settings.gradle.kts`:

```mermaid
flowchart TB
    APP[":app (Android - Kotlin + Jetpack Compose)"]
    DESKTOP[":desktop (JVM Desktop - Compose Multiplatform)"]
    SHARED[":shared (Kotlin Multiplatform - Modelos, Crypto, DataStore, Recurrence)"]

    DESKTOP --> SHARED
    APP -. "Modelos e contratos espelhados (Proto + Compose Android)" .-> SHARED
```

1. **`:app` (Aplicativo Android Principal)**
   - Interface em Jetpack Compose + Material 3 (`ui/screens/`, `ui/components/`, `ui/theme/`).
   - Gerenciamento de estado centralizado via MVVM em `CalendarViewModel` e `CalendarUiState`.
   - Persistência binária com **Proto DataStore** (`activities.pb`, `completed_activities.pb`, `deleted_activities.pb`) e **Preferences DataStore** (`settings`, `sync_preferences`, `json_calendars`).
   - Agendamentos em segundo plano com `AlarmManager`, `WorkManager` e `BroadcastReceiver`.
   - Integração com Google Sign-In, Google Calendar API v3, Google Drive API v3 (`appDataFolder`) e Binder IPC (`LauncherSyncProvider`).
2. **`:shared` (Módulo Kotlin Multiplatform)**
   - Contém modelos serializáveis (`CalendarModels.kt`, `NotificationSettings.kt`), serializadores (`Serializers.kt`), fábrica multiplataforma de DataStore (`DataStoreFactory.kt`), motor de recorrência (`RecurrenceService.kt`) e criptografia (`CryptoHelper.kt`) compartilhados.
3. **`:desktop` (Cliente Desktop JVM)**
   - Interface em Compose Multiplatform (`CommonCalendarScreen.kt`, `SettingsDialog.kt`, `YearlyCalendarView.kt`).
   - Estado gerenciado por `DesktopCalendarViewModel` usando DataStore Preferences e OAuth2 Desktop (`LocalServerReceiver` + `FileDataStoreFactory`).
   - Sincroniza eventos com Google Agenda e com o arquivo compartilhado `TBCalendar_Sync_Data.json` no Google Drive `appDataFolder`.

---

## 2. Arquitetura Interna do Aplicativo Android (`:app`)

```mermaid
flowchart LR
    UI["Compose UI (Screens & Components)"]
    VM["CalendarViewModel (StateFlow&lt;CalendarUiState&gt;)"]
    REC["RecurrenceService &amp; RecurrenceIdParser"]
    REPO["Repositories (Proto &amp; Preferences DataStore)"]
    SYNC["Sync &amp; Backup (ProgressiveSyncService, BackupService)"]
    BG["Workers &amp; Receivers (AlarmManager, WorkManager)"]
    WIDGET["Home Screen Widget (EventListWidgetProvider)"]
    IPC["LauncherSyncProvider (ContentProvider IPC)"]

    UI --> VM
    VM --> REC
    VM --> REPO
    VM --> SYNC
    VM --> BG
    VM --> WIDGET
    SYNC --> REPO
    BG --> REPO
    BG --> SYNC
    IPC --> SYNC
```

### 2.1. Camada de Apresentação e Estado (`CalendarViewModel`)
- `CalendarViewModel` mantém um único `StateFlow<CalendarUiState>` consumido pelas telas (`CalendarScreen`, `CreateActivityScreen`, `SyncSettingsScreen`, `BackupScreen`, `TrashScreen`, `CompletedTasksScreen`, etc.).
- **Ciclo de observação controlado:** A observação de atividades do mês (`observeActivitiesForMonth`), dos repositórios de lixeira/concluídas e da combinação de calendários JSON importados com atividades (`loadJsonCalendars` via `combine`) cancela o `Job` anterior antes de iniciar um novo `collect`, evitando coletores duplicados e mantendo `jsonHolidays` e `jsonCalendarActivitiesForSelectedDate` sempre sincronizados após importações, restaurações e sincronizações (com auto-recuperação de calendários predefinidos caso as atividades locais tenham sido perdidas por builds anteriores).
- **Cache de grade mensal:** `updateCalendarDays()` e `updateTasksForSelectedDate()` utilizam chaves de cache em memória (`cachedCalendarDays`, `cachedBirthdays`, `cachedNotes`, incluindo contagem e assinatura de visibilidade dos calendários JSON) invalidadas explicitamente em mutações.

### 2.2. Persistência Local e Integridade dos Dados

| Repositório | Armazenamento | Esquema / Formato | Conteúdo |
|---|---|---|---|
| `ActivityRepository` | Proto DataStore (`activities.pb`) | `activity.proto` | Eventos, tarefas, notas, aniversários e itens JSON importados |
| `CompletedActivityRepository` | Proto DataStore (`completed_activities.pb`) | `activity.proto` | Tarefas concluídas e instâncias recorrentes finalizadas |
| `DeletedActivityRepository` | Proto DataStore (`deleted_activities.pb`) | `trash.proto` | Lixeira preservando `id`, `deletedAt`, `deletedBy`, `rollover`, `isFromGoogle`, notificações e exclusões |
| `SettingsRepository` | Preferences DataStore (`settings`) | Chave-valor | Tema, filtros, idioma, `synced_devices_json`, flags de criptografia e segredos |
| `SyncRepository` | Preferences DataStore (`sync_preferences`) | Chave-valor | `last_sync_time` da sincronização incremental do Google Calendar |
| `AlarmRepository` | `SharedPreferences` (`alarm_preferences`) | JSON | Despertadores independentes e dias de repetição |

- Todas as substituições em massa feitas por sincronização (`replaceAllActivities`, `replaceAllCompletedActivities`, `replaceAllDeletedActivities`) ocorrem em **transação única atômica** no DataStore, impedindo perda de dados em caso de interrupção entre limpeza e gravação.

---

## 3. Segurança e Criptografia Zero-Knowledge

1. **Armazenamento de Segredos Locais (`SecretStorage`):**
   - A senha de criptografia e a chave de API do Gemini são protegidas em repouso no `SettingsRepository` por uma chave AES-256 GCM não exportável armazenada no `AndroidKeyStore` (`tbc_local_secrets_v1`), migrada automaticamente na inicialização em `TheBigCalendarApplication`.
2. **Criptografia de Backups e Nuvem (`CryptoHelper`):**
   - Derivação de chave com `PBKDF2WithHmacSHA256` (210.000 iterações na versão v2, mantendo retrocompatibilidade controlada com v1 de 10.000 iterações), `salt` aleatório de 16 bytes e `IV` de 12 bytes via `SecureRandom`.
   - Cifragem autenticada com `AES/GCM/NoPadding` (tag de 128 bits).
   - **Proteção contra falha de senha:** Uma senha digitada incorretamente durante a sincronização lança `DecryptionFailedException` e solicita a senha na UI **sem apagar** a configuração local de criptografia já salva.
3. **IPC e Armazenamento Compartilhado:**
   - `LauncherSyncProvider` valida o UID chamador via `Binder.getCallingUid()` antes de aceitar chamadas de sincronização da Viagara Launcher.
   - Quando a criptografia está ativada, o JSON em texto plano no armazenamento externo (`Documents/TheBigCalendar/TBCalendar_Sync_Data.json`) é removido e bloqueado.
   - `android:allowBackup="false"` e `network_security_config` restringem extração de backup do sistema e tráfego não-HTTPS.

---

## 4. Motor de Recorrência e Identidade de Instâncias

### 4.1. `RecurrenceService` e Formato de Regras
- Suporta shorthands internos (`DAILY`, `WEEKLY`, `MONTHLY`, `YEARLY`) e regras completas (`FREQ=HOURLY|DAILY|WEEKLY|MONTHLY|YEARLY;INTERVAL=N;BYDAY=...;UNTIL=...;COUNT=...`).
- Aceita e normaliza automaticamente o prefixo `RRULE:` retornado pela Google Calendar API e comandos em linguagem natural vindos do assistente Gemini.
- `toGoogleRRule()` converte regras internas no padrão RFC 5545 exigido pelo Google Calendar (`RRULE:FREQ=...`).
- O cálculo de ocorrências mensais e anuais usa deslocamento direto a partir de `baseDate` (`baseDate.plusYears(offset)` / `plusMonths(offset)`), preservando corretamente aniversários/recorrências de **29 de fevereiro** em anos bissextos futuros sem deriva para 28/02.
- O cálculo semanal com `BYDAY` alinha a semana ao domingo de `baseDate` antes de aplicar o `INTERVAL`, garantindo que intervalos maiores que 1 semana não invadam a semana seguinte.

### 4.2. `RecurrenceIdParser`
- Instâncias recorrentes geradas dinamicamente usam o padrão estrito:
  - Diária/Semanal/Mensal/Anual: `<baseId>_yyyy-MM-dd`
  - Horária (`HOURLY`): `<baseId>_yyyy-MM-dd_HH:mm`
- `RecurrenceIdParser` valida exclusivamente contra a regex `^(.+)_(\d{4}-\d{2}-\d{2})(?:_(\d{2}:\d{2}))?$`. Dessa forma, IDs nativos do Google Calendar ou IDs legados que contenham underscores (ex.: `google_evt_123`, `sample_birthday_1`) nunca são confundidos com instâncias sintéticas.
- Ao concluir a primeira ocorrência (data base) de uma atividade recorrente, ela é gravada no `CompletedActivityRepository` com um ID sintético de instância (`RecurrenceIdParser.buildInstanceId(...)`), enquanto a atividade base permanece ativa com a data/instância registrada em `excludedDates` ou `excludedInstances`.

---

## 5. Arquitetura de Sincronização (Google Agenda, Google Drive e Desktop)

O sistema possui dois canais complementares de sincronização na nuvem e um canal local IPC:

```mermaid
sequenceDiagram
    participant User as Usuario / Worker
    participant VM as CalendarViewModel / SyncWorker
    participant GCal as ProgressiveSyncService (Calendar API)
    participant Drive as BackupService (Drive AppData)
    participant Local as Proto DataStore

    User->>VM: Acao de Sync (Manual, Login ou Periodico)
    VM->>GCal: syncProgressively(account)
    GCal->>GCal: Fase 1 (-1m..+2m + Birthdays) & Fase 2 (-12m..+12m)
    GCal->>Local: Merge preservando metadados locais, lixeira e concluidos
    VM->>Drive: syncActivitiesWithCloud(account)
    Drive->>Drive: Baixa TBCalendar_Sync_Data.json (descriptografa se necessario)
    Drive->>Drive: Merge por lastModified e deletedActivityTimestamps
    Drive->>Local: replaceAllActivities / Completed / Deleted (atomico)
    Drive->>Drive: Envia JSON consolidado (criptografado se habilitado)
```

### 5.1. Sincronização com Google Agenda (`ProgressiveSyncService`)
- **Autenticação (`GoogleAuthService`):** Solicita os escopos `CalendarScopes.CALENDAR`, `CalendarScopes.CALENDAR_EVENTS` e `DriveScopes.DRIVE_APPDATA`.
- **Sincronização em 2 fases:**
  - **Fase 1 (`performQuickSync`):** Busca a janela crítica de `-1` a `+2` meses e descobre calendários de aniversários/contatos dinamicamente via `calendarList().list()`.
  - **Fase 2 (`performBackgroundSync`):** Busca o restante da janela (`+2` a `+12` meses e `-12` a `-1` meses).
- **Sincronização incremental segura:** Utiliza `setUpdatedMin(lastSyncTime)` com `setShowDeleted(true)`. Caso o servidor retorne **HTTP 410 Gone** (`updatedMin` expirado), realiza fallback automático para busca completa no período.
- **Preservação de estado local:** Eventos excluídos localmente (`DeletedActivityRepository`) ou já concluídos (`CompletedActivityRepository`) não são recriados; eventos existentes mantêm `notificationSettings`, `visibility`, `rollover`, `showInCalendar`, `excludedDates` e `excludedInstances`.
- **Envio de alterações do usuário:**
  - Criar/editar atividades com sincronização ativa envia eventos para a agenda `"primary"` convertendo datas de dia inteiro para fim exclusivo (`end.date = date + 1 dia`) e regras de repetição via `toGoogleRRule()`.
  - Concluir uma tarefa localmente **não** apaga o evento no Google Agenda; apenas a exclusão explícita remove o evento remoto.

### 5.2. Sincronização Cross-Device via Google Drive (`BackupService.syncActivitiesWithCloud` & Desktop)
- Armazena o estado consolidado em `TBCalendar_Sync_Data.json` na pasta oculta `appDataFolder` do usuário.
- Serializado com `cloudSyncMutex` no Android e no Desktop para evitar condições de corrida entre execuções na nuvem, e com `localSyncMutex` em `BackupService` ao ler, mesclar (`mergeSyncState`) e gravar os repositórios locais, evitando que sincronizações com o Drive e com a Viagara Launcher sobrescrevam calendários JSON importados (`JSON_IMPORTED_*`).
- **Resolução de conflitos (`mergeSyncState`):**
  - Itens JSON importados (`JSON_IMPORTED_*`) permanecem estritamente locais (preservados em `finalActive`/`finalCompleted`, mas omitidos de `mergedCustomActive`/`mergedCustomCompleted` e da saída enviada à Viagara Launcher e ao Drive).
  - Conflitos de edição entre dispositivos são resolvidos pelo maior `lastModified`.
  - Conflitos entre exclusão e restauração/edição usam `deletedActivityTimestamps` vs. `lastModified`: uma atividade restaurada ou modificada após o timestamp de exclusão prevalece sobre a exclusão antiga.
  - Atualiza a lista de dispositivos ativos (`devices`) mantendo registros dos últimos 30 dias.

### 5.3. Sincronização Periódica em Segundo Plano (`GoogleCalendarSyncWorker`)
- Agendada via `WorkManager.enqueueUniquePeriodicWork(..., ExistingPeriodicWorkPolicy.UPDATE, ...)` a cada 24 horas com restrição `NetworkType.CONNECTED`.
- Executa `ProgressiveSyncService` seguido de `BackupService.syncActivitiesWithCloud`. Se o arquivo no Drive exigir senha não configurada localmente (`DecryptionRequiredException`), encerra sem retry infinito.

### 5.4. Sincronização Local com Viagara Launcher (`LauncherSyncProvider` & `SyncSettingsScreen`)
- Expõe o método `METHOD_SYNC` via `ContentProvider` com verificação de UID chamador (`dev.viagaralauncher` ou o próprio app).
- Reutiliza `BackupService.syncWithJsonPayload`, compartilha o mesmo motor `mergeSyncState` e notifica widgets (`EventListWidgetProvider`) e UI (`ACTION_INTERNAL_SYNC_REFRESH`).
- Em `SyncSettingsScreen`, o usuário pode habilitar/pausar a sincronização com a Viagara Launcher (`is_launcher_sync_enabled`), disparar sincronização manual e optar por enfileirar automaticamente novos itens vindos da launcher (`sync_launcher_to_google` + `pending_launcher_google_sync_ids`) para envio ao Google Agenda via `BackupService.pushPendingLauncherActivitiesToGoogle` (sem bloquear chamadas Binder IPC quando offline).

---

## 6. Notificações, Alarmes, Rollover e Widgets

1. **Notificações (`NotificationService`, `NotificationReceiver`, `NotificationWorker`):**
   - `NotificationService` agenda alarmes exatos no `AlarmManager` (`FLAG_UPDATE_CURRENT`) e agenda um `OneTimeWorkRequest` de backup no `NotificationWorker`.
   - `NotificationWorker` usa o mesmo cálculo de disparo (`notificationTime`, offsets personalizados e `LocalDateTime.minusMinutes`) que `NotificationService`.
   - `NotificationReceiver` processa disparo (`ACTION_VIEW_ACTIVITY`), adiamento (`ACTION_SNOOZE`), conclusão pela notificação (`ACTION_DISMISS`), reagendamento após boot (`ACTION_BOOT_COMPLETED`) e rollover.
2. **Rollover de Meia-Noite (`RolloverManager`, `RolloverWorker`):**
   - Executado na inicialização do app, por alarme exato às `00:00:05`, em mudanças de data/fuso horário e periodicamente a cada 12h via `RolloverWorker`.
   - Move tarefas não concluídas e não recorrentes com `rollover = true` de dias anteriores para a data atual, reagenda notificações, atualiza widgets e sincroniza com o launcher local.
3. **Widgets (`EventListWidgetProvider`, `EventListRemoteViewsFactory`):**
   - Lê diretamente o `ActivityRepository`, expande ocorrências recorrentes para hoje (e amanhã no período noturno) e reflete alterações disparadas pelo ViewModel, notificações ou sincronizações.
