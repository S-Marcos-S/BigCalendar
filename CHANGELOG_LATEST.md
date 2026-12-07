### Big Calendar v1.8.17
- Substituicao completa do Firebase por telemetria opt-in open-source com Aptabase e GlitchTip/Sentry SDK.
- Criptografia reforcada para PBKDF2-HMAC-SHA256 com 210.000 iteracoes (mantendo compatibilidade com backups antigos) e armazenamento local seguro via AndroidKeyStore.
- Bloqueio de escrita em texto plano em TBCalendar_Sync_Data.json quando a criptografia estiver ativada, mantendo sincronizacao local autenticada via Binder IPC.
- Endurecimento de seguranca: allowBackup desativado, configuracao HTTPS estrita, API key via cabecalho HTTP e reducao de superficies exportadas.
---
