### Big Calendar v1.9.0
- Adicionada sincronização local bidirecional com a Viagara Launcher via ContentProvider, com seção dedicada nas configurações de sincronização e envio opcional para o Google Agenda.
- Adicionado verificador e instalador interno de atualizações com opção de canal beta.
- Implementadas cores de feriados e eventos de calendários JSON importados no calendário anual (`YearlyCalendarView`).
- Corrigido o desaparecimento de calendários importados após sincronizações, o travamento do menu lateral ao voltar dos apps recentes e as linhas escuras no calendário mensal.
- Fortalecida a sincronização com o Google Agenda e Drive (`GoogleCalendarSyncWorker`, `RecurrenceIdParser`, `RRULE`, anos bissextos, mutex unificado e resolução de conflitos por timestamp).
- Removido o Firebase em favor de diagnóstico opcional (opt-in) e reforçada a segurança local de senhas e chaves com `SecretStorage`.
---
