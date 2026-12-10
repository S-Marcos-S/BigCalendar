# Funcionamento da Sincronização com o Google

Este documento descreve o funcionamento da autenticação do Google, do serviço de backup/sincronização no Google Drive (`appDataFolder`), da sincronização progressiva com a Google Calendar API e do worker periódico em segundo plano no Big Calendar.

Para uma visão completa de como todos os módulos e camadas do aplicativo se encaixam, consulte também [ARCHITECTURE.md](../ARCHITECTURE.md).

---

## 1. Autenticação com o Google (`GoogleAuthService`)

A autenticação utiliza `GoogleSignIn` para obter a conta ativa do usuário com os escopos mínimos necessários para Agenda e pasta oculta do aplicativo no Drive:

- **Arquivo:** [GoogleAuthService.kt](../app/src/main/java/com/mss/thebigcalendar/service/GoogleAuthService.kt)
- **Escopos solicitados:**
  - `CalendarScopes.CALENDAR`
  - `CalendarScopes.CALENDAR_EVENTS`
  - `DriveScopes.DRIVE_APPDATA`
- **Operações:** `getSignInIntent()`, `handleSignInResult()`, `getLastSignedInAccount()` e `signOut()`.

---

## 2. Sincronização com o Google Agenda (`ProgressiveSyncService`)

- **Arquivo:** [ProgressiveSyncService.kt](../app/src/main/java/com/mss/thebigcalendar/service/ProgressiveSyncService.kt)
- **Serviço de cliente:** [GoogleCalendarService.kt](../app/src/main/java/com/mss/thebigcalendar/service/GoogleCalendarService.kt)

### 2.1. Fluxo em Duas Fases (`syncProgressively`)
1. **Fase 1 (`performQuickSync`):**
   - Sincroniza a janela prioritária de 1 mês anterior até 2 meses seguintes.
   - Descobre calendários de aniversários e contatos dinamicamente via `calendarList().list()` (`fetchBirthdayEvents`), além de consultar `addressbook#contacts@group.v.calendar.google.com` com paginação.
2. **Fase 2 (`performBackgroundSync`):**
   - Sincroniza o restante da janela anual (`+2` a `+12` meses e `-12` a `-1` meses).

### 2.2. Busca Incremental e Fallback (`fetchEventsForPeriod`)
- Utiliza `setUpdatedMin(lastSyncTime)` combinado com `setShowDeleted(true)` para receber apenas eventos criados, alterados ou cancelados desde a última sincronização (`SyncRepository`).
- Se a API retornar **HTTP 410 Gone** (`updatedMin` expirado), o serviço executa fallback automático para busca completa no período.

### 2.3. Conversão, Proteção de Metadados e Regras RFC 5545
- `convertEventsToActivities`:
  - Ignora eventos cujo `id` esteja na lixeira (`DeletedActivityRepository`) ou já tenha sido concluído (`CompletedActivityRepository`).
  - Preserva metadados locais de eventos existentes (configurações de notificação, visibilidade, `rollover`, `showInCalendar`, `excludedDates`, `excludedInstances` e cor personalizada).
  - Normaliza regras `RRULE:` via `RecurrenceService.normalizeRecurrenceRule()`.
- No sentido inverso (`CalendarViewModel.insertGoogleCalendarEvent` e `updateGoogleCalendarEvent`):
  - Eventos de dia inteiro utilizam `end.date` exclusivo (`date + 1 dia`) conforme especificação da Google Calendar API.
  - Regras de recorrência são convertidas com `RecurrenceService.toGoogleRRule()`.
  - Concluir uma tarefa localmente no Big Calendar **não** exclui o evento no Google Agenda; a remoção remota ocorre somente em exclusões explícitas.

---

## 3. Backup e Sincronização Cross-Device no Google Drive (`GoogleDriveService` e `BackupService`)

- **Arquivos:**
  - [GoogleDriveService.kt](../app/src/main/java/com/mss/thebigcalendar/service/GoogleDriveService.kt)
  - [BackupService.kt](../app/src/main/java/com/mss/thebigcalendar/data/service/BackupService.kt)
  - [DesktopCalendarViewModel.kt](../desktop/src/desktopMain/kotlin/DesktopCalendarViewModel.kt)

### 3.1. Backups Manuais e Automáticos
- Os backups manuais/automáticos (`TBCalendar_Backup_*.json`) são salvos no espaço isolado `appDataFolder` do Google Drive (ou via SAF localmente), com suporte a limpeza automática (`pruneCloudBackups` / `pruneLocalBackups`) e criptografia zero-knowledge AES-256-GCM (`CryptoHelper`).

### 3.2. Sincronização Unificada (`TBCalendar_Sync_Data.json`)
- Protegida por `cloudSyncMutex` contra execuções paralelas.
- Busca o arquivo mais recente (`trashed = false`, ordenado por `modifiedTime desc`) no `appDataFolder`.
- Se criptografado, descriptografa com a senha local armazenada no `SecretStorage` (`AndroidKeyStore`) ou solicita senha ao usuário sem apagar a configuração de criptografia caso a senha informada esteja errada.
- Executa `mergeSyncState`:
  - Filtra itens JSON importados (`JSON_IMPORTED_*`) para que permaneçam estritamente locais.
  - Resolve conflitos de edição por `lastModified` e conflitos entre exclusão e restauração usando `deletedActivityTimestamps`.
  - Persiste o resultado localmente de forma atômica (`replaceAllActivities`, `replaceAllCompletedActivities`, `replaceAllDeletedActivities`).
  - Atualiza a lista de dispositivos sincronizados (`devices`) nos últimos 30 dias e envia o JSON consolidado de volta ao Drive.

---

## 4. Sincronização Manual e Periódica em Segundo Plano

- **Manual (`CalendarViewModel.onManualSync` / `syncGoogleCalendarSimple`):**
  - Executa primeiro a sincronização do Google Agenda (`ProgressiveSyncService`) e em seguida a sincronização cross-device no Google Drive (`BackupService.syncActivitiesWithCloud`).
- **Automática (`GoogleCalendarSyncWorker`):**
  - Arquivo: [GoogleCalendarSyncWorker.kt](../app/src/main/java/com/mss/thebigcalendar/worker/GoogleCalendarSyncWorker.kt)
  - Agendado via `WorkManager.enqueueUniquePeriodicWork` com frequência diária e restrição de rede conectada (`NetworkType.CONNECTED`), executando tanto `ProgressiveSyncService` quanto `BackupService.syncActivitiesWithCloud`.
