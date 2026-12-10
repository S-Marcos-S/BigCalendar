package com.mss.thebigcalendar.service

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import com.mss.thebigcalendar.data.model.VisibilityLevel
import com.mss.thebigcalendar.data.repository.ActivityRepository
import com.mss.thebigcalendar.data.repository.SettingsRepository
import com.mss.thebigcalendar.data.repository.DeletedActivityRepository
import com.mss.thebigcalendar.data.repository.CompletedActivityRepository
import com.mss.thebigcalendar.data.service.BackupService
import com.mss.thebigcalendar.data.repository.BackupType
import com.mss.thebigcalendar.service.GoogleAuthService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class NotificationReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "NotificationReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        
        try {
            when (intent.action) {
                NotificationService.ACTION_VIEW_ACTIVITY -> {
                    // ✅ Exibir a notificação visual quando o alarme for acionado
                    handleViewActivity(context, intent)
                }
                NotificationService.ACTION_SNOOZE -> {
                    handleSnooze(context, intent)
                }
                NotificationService.ACTION_DISMISS -> {
                    handleDismiss(context, intent)
                }
                NotificationService.ACTION_AUTO_BACKUP -> {
                    handleAutoBackup(context)
                }
                Intent.ACTION_BOOT_COMPLETED -> {
                    // Reagendar todas as notificações após reinicialização
                    scheduleAllNotificationsAfterBoot(context)
                }
                RolloverManager.ACTION_MIDNIGHT_ROLLOVER -> {
                    handleMidnightRollover(context)
                }
                Intent.ACTION_DATE_CHANGED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED -> {
                    handleDateOrTimeChanged(context)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "🔔 Erro no NotificationReceiver", e)
        }
    }

    /**
     * Exibe a notificação visual quando o alarme for acionado
     */
    private fun handleViewActivity(context: Context, intent: Intent) {
        val activityId = intent.getStringExtra(NotificationService.EXTRA_ACTIVITY_ID)
        val activityTitle = intent.getStringExtra(NotificationService.EXTRA_ACTIVITY_TITLE)
        val activityDate = intent.getStringExtra(NotificationService.EXTRA_ACTIVITY_DATE)
        val activityTime = intent.getStringExtra(NotificationService.EXTRA_ACTIVITY_TIME)
        
        Log.d(TAG, "🔔 handleViewActivity chamado para ID: $activityId")
        
        // ✅ Verificação imediata: se a atividade foi deletada, não processar a notificação
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        
        scope.launch {
            try {
                val repository = ActivityRepository(context)
                val activities = repository.activities.first()

                val parsedInstance = activityId?.let { RecurrenceIdParser.parse(it) }
                val baseId = parsedInstance?.baseId ?: (activityId ?: "")

                // Verify base activity still exists in repository
                val baseActivity = activities.find { it.id == baseId }
                if (baseActivity == null) {
                    Log.d(TAG, "Activity $activityId no longer exists; cancelling notification")
                    val notificationService = NotificationService(context)
                    notificationService.cancelNotification(activityId ?: "")
                    return@launch
                }

                if (!baseActivity.notificationSettings.isEnabled ||
                    baseActivity.notificationSettings.notificationType == com.mss.thebigcalendar.data.model.NotificationType.NONE
                ) {
                    Log.d(TAG, "Notifications disabled for ${baseActivity.title}; cancelling")
                    val notificationService = NotificationService(context)
                    notificationService.cancelNotification(activityId ?: "")
                    return@launch
                }

                val recurrenceService = RecurrenceService()
                val isRecurring = recurrenceService.isRecurring(baseActivity)

                val alarmDate = parsedInstance?.date ?: activityDate ?: baseActivity.date

                if (!isRecurring) {
                    // Para atividades NÃO RECORRENTES:
                    // Se a data do alarme for diferente da data atual da atividade no repositório,
                    // o agendamento foi remarcado para outra data! Este alarme é obsoleto (stale).
                    if (alarmDate.isNotBlank() && alarmDate != baseActivity.date) {
                        Log.d(TAG, "🔔 Alarme obsoleto detectado para atividade única ${baseActivity.title}. Data do alarme: $alarmDate, data atual: ${baseActivity.date}. Cancelando sem exibir.")
                        val notificationService = NotificationService(context)
                        notificationService.cancelNotification(activityId ?: "")
                        return@launch
                    }
                } else {
                    // Para atividades RECORRENTES:
                    // Verificar se a instância específica foi excluída ou marcada como concluída
                    val isExcluded = if (baseActivity.recurrenceRule?.startsWith("FREQ=HOURLY") == true) {
                        activityId != null && baseActivity.excludedInstances.contains(activityId)
                    } else {
                        alarmDate.isNotBlank() && baseActivity.excludedDates.contains(alarmDate)
                    }

                    if (isExcluded) {
                        Log.d(TAG, "🔔 Instância $activityId foi marcada como concluída/excluída - cancelando notificação sem exibir")
                        val notificationService = NotificationService(context)
                        notificationService.cancelNotification(activityId ?: "")
                        return@launch
                    }
                }

                val realActivity = if (isRecurring) {
                    baseActivity.copy(
                        id = activityId ?: "${baseActivity.id}_$alarmDate",
                        date = alarmDate
                    )
                } else {
                    baseActivity
                }

                Log.d(TAG, "🔔 Atividade válida encontrada, exibindo notificação: ${realActivity.title}")
                Log.d(TAG, "🔔 Visibilidade da atividade: ${realActivity.visibility}")

                // ✅ Verificar se é notificação de alta visibilidade
                if (realActivity.visibility == com.mss.thebigcalendar.data.model.VisibilityLevel.HIGH) {
                    Log.d(TAG, "🔔 Atividade de alta visibilidade - iniciando serviço especializado")
                    val highVisibilityIntent = Intent(context, com.mss.thebigcalendar.service.HighVisibilityNotificationService::class.java).apply {
                        action = com.mss.thebigcalendar.service.HighVisibilityNotificationService.ACTION_SHOW_NOTIFICATION
                        putExtra(com.mss.thebigcalendar.service.HighVisibilityNotificationService.EXTRA_ACTIVITY_ID, realActivity.id)
                        putExtra(com.mss.thebigcalendar.service.HighVisibilityNotificationService.EXTRA_ACTIVITY_TITLE, realActivity.title)
                        putExtra(com.mss.thebigcalendar.service.HighVisibilityNotificationService.EXTRA_ACTIVITY_DESCRIPTION, realActivity.description)
                        putExtra(com.mss.thebigcalendar.service.HighVisibilityNotificationService.EXTRA_ACTIVITY_DATE, realActivity.date)
                        putExtra(com.mss.thebigcalendar.service.HighVisibilityNotificationService.EXTRA_ACTIVITY_TIME, realActivity.startTime?.toString())
                    }
                    context.startService(highVisibilityIntent)
                } else {
                    withContext(Dispatchers.Main) {
                        val notificationService = NotificationService(context)
                        notificationService.showNotification(realActivity)
                    }
                }

                // ✅ Se for recorrente, agendar a próxima ocorrência
                if (isRecurring) {
                    Log.d(TAG, "🔔 Agendando próxima ocorrência para atividade recorrente: ${baseActivity.title}")
                    val currentLocalDate = try {
                        java.time.LocalDate.parse(alarmDate)
                    } catch (e: Exception) {
                        java.time.LocalDate.now()
                    }
                    val nextOccurrenceDate = recurrenceService.getNextOccurrence(baseActivity, currentLocalDate)
                    if (nextOccurrenceDate != null) {
                        val nextActivity = baseActivity.copy(
                            id = "${baseActivity.id}_${nextOccurrenceDate}",
                            date = nextOccurrenceDate.toString()
                        )
                        val notificationService = NotificationService(context)
                        notificationService.scheduleNotification(nextActivity)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "❌ Erro ao processar notificação no repositório", e)
            }
        }
    }

    /**
     * Adia a notificação por alguns minutos
     */
    private fun handleSnooze(context: Context, intent: Intent) {
        val activityId = intent.getStringExtra(NotificationService.EXTRA_ACTIVITY_ID)
        val snoozeMinutes = intent.getIntExtra("snooze_minutes", 5)
        
        Log.d(TAG, "🔔 Adiando notificação por $snoozeMinutes minutos para atividade: $activityId")
        
                    // Cancelar a notificação imediatamente
            val notificationService = NotificationService(context)
            if (activityId != null) {
                notificationService.cancelNotification(activityId)
                Log.d(TAG, "🔔 Notificação cancelada imediatamente")
            }
        
        // Usar CoroutineScope com SupervisorJob para evitar cancelamento
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        
        scope.launch {
            try {
                val repository = ActivityRepository(context)
                
                // Usar first() em vez de collect() para obter apenas o primeiro valor
                val activities = repository.activities.first()
                
                val parsedInstance = activityId?.let { RecurrenceIdParser.parse(it) }
                val activityExists = activities.any {
                    it.id == activityId || (parsedInstance != null && it.id == parsedInstance.baseId)
                }

                if (!activityExists) {
                    Log.d(TAG, "Activity $activityId deleted; cancelling snooze")
                    return@launch
                }

                val isRecurringInstance = parsedInstance != null

                val activity: com.mss.thebigcalendar.data.model.Activity? = if (isRecurringInstance) {
                    val baseId = parsedInstance!!.baseId
                    val baseActivity = activities.find { it.id == baseId }

                    if (baseActivity != null && baseActivity.recurrenceRule?.isNotEmpty() == true) {
                        baseActivity
                    } else {
                        activities.find { it.id == activityId } ?: baseActivity
                    }
                } else {
                    activities.find { it.id == activityId }
                }
                
                Log.d(TAG, "🔍 Buscando atividade para adiar - ID: $activityId")
                Log.d(TAG, "📋 Total de atividades disponíveis: ${activities.size}")
                Log.d(TAG, "🔍 IDs disponíveis: ${activities.map { it.id }}")
                Log.d(TAG, "🔄 É instância recorrente: $isRecurringInstance")
                
                if (activity != null) {
                    Log.d(TAG, "🔔 Atividade encontrada para adiar: ${activity.title}")
                    Log.d(TAG, "🔔 Atividade ID: ${activity.id}")
                    Log.d(TAG, "🔔 Atividade recurrenceRule: ${activity.recurrenceRule}")
                    Log.d(TAG, "🔔 Atividade é recorrente: ${activity.recurrenceRule?.isNotEmpty() == true}")
                    
                    // Criar uma atividade temporária com horário ajustado
                    val currentTime = LocalDateTime.now()
                    val snoozedTime = currentTime.plusMinutes(snoozeMinutes.toLong())
                    
                    if (activity.recurrenceRule?.isNotEmpty() == true) {
                        // Para atividades recorrentes, criar instância específica adiada e salvar no repositório
                        
                        val originalInstanceDate = parsedInstance?.date ?: activity.date
                        val originalInstanceTime = if (parsedInstance?.time != null && activity.recurrenceRule?.removePrefix("RRULE:")?.startsWith("FREQ=HOURLY", ignoreCase = true) == true) {
                            try {
                                LocalTime.parse(parsedInstance.time)
                            } catch (_: Exception) {
                                activity.startTime
                            }
                        } else {
                            activity.startTime
                        }
                        
                        // Criar ID da instância original para exclusão
                        val originalInstanceId = if (activity.recurrenceRule?.startsWith("FREQ=HOURLY") == true) {
                            val timeString = originalInstanceTime?.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")) ?: "00:00"
                            "${activity.id}_${originalInstanceDate}_${timeString}"
                        } else {
                            "${activity.id}_${originalInstanceDate}"
                        }
                        
                        // Criar nova instância com horário adiado
                        val snoozedActivity = activity.copy(
                            id = if (activity.recurrenceRule?.startsWith("FREQ=HOURLY") == true) {
                                val timeString = snoozedTime.toLocalTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                                "${activity.id}_${snoozedTime.toLocalDate()}_${timeString}"
                            } else {
                                "${activity.id}_${snoozedTime.toLocalDate()}"
                            },
                            startTime = snoozedTime.toLocalTime(),
                            date = snoozedTime.toLocalDate().toString(),
                            recurrenceRule = null // Remover recorrência para que seja tratada como instância única
                        )
                        
                        Log.d(TAG, "🔔 Criando instância adiada para atividade recorrente: ${snoozedActivity.title} - ${snoozedActivity.date} ${snoozedActivity.startTime}")
                        Log.d(TAG, "🔔 Excluindo instância original: $originalInstanceId")
                        Log.d(TAG, "🔔 Data original para exclusão: $originalInstanceDate")
                        Log.d(TAG, "🔔 Atividade base ID: ${activity.id}")
                        Log.d(TAG, "🔔 Atividade base recurrenceRule: ${activity.recurrenceRule}")
                        
                        // Adicionar instância original à lista de exclusões da atividade base
                        val updatedBaseActivity = if (activity.recurrenceRule?.startsWith("FREQ=HOURLY") == true) {
                            val updatedExcludedInstances = activity.excludedInstances + originalInstanceId
                            Log.d(TAG, "🔔 Excluindo instância HOURLY: $originalInstanceId")
                            Log.d(TAG, "🔔 Lista de exclusões atualizada: $updatedExcludedInstances")
                            activity.copy(excludedInstances = updatedExcludedInstances)
                        } else {
                            val updatedExcludedDates = activity.excludedDates + originalInstanceDate
                            Log.d(TAG, "🔔 Excluindo data: $originalInstanceDate")
                            Log.d(TAG, "🔔 Lista de datas excluídas atualizada: $updatedExcludedDates")
                            activity.copy(excludedDates = updatedExcludedDates)
                        }
                        
                        // Salvar a atividade base atualizada com a exclusão
                        repository.saveActivity(updatedBaseActivity)
                        Log.d(TAG, "🔔 Atividade base atualizada com exclusão salva no repositório")
                        
                        // Para atividades HOURLY, remover a instância original específica do repositório
                        if (activity.recurrenceRule?.startsWith("FREQ=HOURLY") == true) {
                            try {
                                repository.deleteActivity(originalInstanceId)
                                Log.d(TAG, "🔔 Instância original HOURLY removida do repositório: $originalInstanceId")
                            } catch (e: Exception) {
                                Log.w(TAG, "⚠️ Erro ao remover instância original HOURLY: $originalInstanceId", e)
                            }
                        }
                        
                        // Salvar a instância adiada no repositório para que apareça no calendário
                        repository.saveActivity(snoozedActivity)
                        
                        // Agendar nova notificação
                        val notificationService = NotificationService(context)
                        notificationService.scheduleNotification(snoozedActivity)
                        
                        // ✅ Marcar atividade como adiada para evitar notificações tardias desnecessárias
                        val prefs = context.getSharedPreferences("notification_tracking", Context.MODE_PRIVATE)
                        prefs.edit().putLong("activity_snoozed_${snoozedActivity.id}", System.currentTimeMillis()).apply()
                        // ✅ Também marcar a atividade base como adiada para evitar notificações tardias do Worker
                        prefs.edit().putLong("activity_snoozed_${activity.id}", System.currentTimeMillis()).apply()
                        Log.d(TAG, "🔔 Atividade marcada como adiada: ${snoozedActivity.id} e base: ${activity.id}")
                        
                        Log.d(TAG, "🔔 Instância recorrente adiada e salva no repositório - instância original excluída - nova notificação agendada para: ${snoozedTime}")
                        
                        // Forçar atualização dos widgets para refletir as mudanças
                        try {
                            val widgetIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                            widgetIntent.component = ComponentName(context, "com.mss.thebigcalendar.widget.EventListWidgetProvider")
                            context.sendBroadcast(widgetIntent)
                            Log.d(TAG, "🔔 Widget atualizado após adiamento")
                        } catch (e: Exception) {
                            Log.w(TAG, "⚠️ Erro ao atualizar widget", e)
                        }
                    } else {
                        // Para atividades não recorrentes, atualizar a atividade original no repositório
                        Log.d(TAG, "🔔 Processando atividade NÃO RECORRENTE: ${activity.title}")
                        Log.d(TAG, "🔔 Horário original: ${activity.startTime}")
                        Log.d(TAG, "🔔 Data original: ${activity.date}")
                        Log.d(TAG, "🔔 Novo horário adiado: ${snoozedTime.toLocalTime()}")
                        Log.d(TAG, "🔔 Nova data adiada: ${snoozedTime.toLocalDate()}")
                        
                        val updatedActivity = activity.copy(
                            startTime = snoozedTime.toLocalTime(),
                            date = snoozedTime.toLocalDate().toString()
                        )
                        
                        Log.d(TAG, "🔔 Atividade atualizada - ID: ${updatedActivity.id}")
                        Log.d(TAG, "🔔 Atividade atualizada - Horário: ${updatedActivity.startTime}")
                        Log.d(TAG, "🔔 Atividade atualizada - Data: ${updatedActivity.date}")
                        
                        // Salvar a atividade atualizada no repositório
                        repository.saveActivity(updatedActivity)
                        Log.d(TAG, "🔔 Atividade salva no repositório com novo horário")
                        
                        // Agendar nova notificação com a atividade atualizada
                        val notificationService = NotificationService(context)
                        notificationService.scheduleNotification(updatedActivity)
                        Log.d(TAG, "🔔 Nova notificação agendada para: ${snoozedTime}")
                        
                        // ✅ Marcar atividade como adiada para evitar notificações tardias desnecessárias
                        val prefs = context.getSharedPreferences("notification_tracking", Context.MODE_PRIVATE)
                        prefs.edit().putLong("activity_snoozed_${updatedActivity.id}", System.currentTimeMillis()).apply()
                        // ✅ Também marcar a atividade original como adiada para evitar notificações tardias do Worker
                        prefs.edit().putLong("activity_snoozed_${activity.id}", System.currentTimeMillis()).apply()
                        Log.d(TAG, "🔔 Atividade marcada como adiada: ${updatedActivity.id} e original: ${activity.id}")
                        
                        Log.d(TAG, "🔔 Atividade não recorrente atualizada no repositório com novo horário")
                    }
                    
                    Log.d(TAG, "🔔 Notificação adiada com sucesso para: ${snoozedTime}")
                    
                } else {
                    Log.w(TAG, "⚠️ Atividade não encontrada para adiar: $activityId")
                }
            } catch (e: Exception) {
                Log.e(TAG, "❌ Erro ao adiar notificação", e)
            }
        }
    }

    /**
     * Marca a atividade como concluída e cancela a notificação
     */
    private fun handleDismiss(context: Context, intent: Intent) {
        val activityId = intent.getStringExtra(NotificationService.EXTRA_ACTIVITY_ID)
        
        Log.d(TAG, "🔔 Marcando atividade como concluída: $activityId")
        
        if (activityId != null) {
            // Cancelar a notificação imediatamente
            val notificationService = NotificationService(context)
            notificationService.cancelNotification(activityId)
            Log.d(TAG, "🔔 Notificação cancelada imediatamente")
            
            // Usar CoroutineScope com SupervisorJob para evitar cancelamento
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            
            scope.launch {
                try {
                    val repository = ActivityRepository(context)
                    val completedRepository = com.mss.thebigcalendar.data.repository.CompletedActivityRepository(context)
                    val recurrenceService = com.mss.thebigcalendar.service.RecurrenceService()
                    
                    val parsedInstance = RecurrenceIdParser.parse(activityId)

                    if (parsedInstance != null) {
                        val baseId = parsedInstance.baseId
                        val instanceDate = parsedInstance.date

                        val activities = repository.activities.first()
                        val baseActivity = activities.find { it.id == baseId }

                        if (baseActivity != null) {
                            if (recurrenceService.isRecurring(baseActivity)) {
                                val now = System.currentTimeMillis()
                                val instanceToComplete = baseActivity.copy(
                                    id = activityId,
                                    date = instanceDate,
                                    isCompleted = true,
                                    showInCalendar = false,
                                    lastModified = now
                                )

                                completedRepository.addCompletedActivity(instanceToComplete)

                                val isHourly = baseActivity.recurrenceRule?.removePrefix("RRULE:")?.startsWith("FREQ=HOURLY", ignoreCase = true) == true
                                val updatedBaseActivity = if (isHourly) {
                                    val instanceTime = parsedInstance.time?.let {
                                        try { LocalTime.parse(it) } catch (_: Exception) { baseActivity.startTime }
                                    } ?: baseActivity.startTime
                                    val instanceId = RecurrenceIdParser.buildInstanceId(
                                        baseActivity.id,
                                        instanceDate,
                                        instanceTime ?: LocalTime.of(0, 0)
                                    )
                                    baseActivity.copy(
                                        excludedInstances = (baseActivity.excludedInstances + instanceId).distinct(),
                                        lastModified = now
                                    )
                                } else {
                                    baseActivity.copy(
                                        excludedDates = (baseActivity.excludedDates + instanceDate).distinct(),
                                        lastModified = now
                                    )
                                }

                                repository.saveActivity(updatedBaseActivity)

                                val specificInstance = activities.find { it.id == activityId }
                                if (specificInstance != null) {
                                    repository.deleteActivity(activityId)
                                }
                            } else {
                                val completedActivity = baseActivity.copy(
                                    id = activityId,
                                    date = instanceDate,
                                    isCompleted = true,
                                    showInCalendar = false,
                                    lastModified = System.currentTimeMillis()
                                )
                                completedRepository.addCompletedActivity(completedActivity)
                                repository.deleteActivity(baseId)
                                repository.deleteActivity(activityId)
                            }
                        }
                    } else {
                        val activities = repository.activities.first()
                        val activity = activities.find { it.id == activityId }
                        if (activity != null) {
                            val now = System.currentTimeMillis()
                            if (recurrenceService.isRecurring(activity)) {
                                val activityDate = activity.date
                                val isHourly = activity.recurrenceRule?.removePrefix("RRULE:")?.startsWith("FREQ=HOURLY", ignoreCase = true) == true
                                val syntheticId = if (isHourly) {
                                    RecurrenceIdParser.buildInstanceId(activity.id, activityDate, activity.startTime ?: LocalTime.of(0, 0))
                                } else {
                                    RecurrenceIdParser.buildInstanceId(activity.id, activityDate)
                                }
                                val instanceToComplete = activity.copy(
                                    id = syntheticId,
                                    date = activityDate,
                                    isCompleted = true,
                                    showInCalendar = false,
                                    lastModified = now
                                )
                                completedRepository.addCompletedActivity(instanceToComplete)
                                val updatedBase = if (isHourly) {
                                    activity.copy(
                                        excludedInstances = (activity.excludedInstances + syntheticId).distinct(),
                                        lastModified = now
                                    )
                                } else {
                                    activity.copy(
                                        excludedDates = (activity.excludedDates + activityDate).distinct(),
                                        lastModified = now
                                    )
                                }
                                repository.saveActivity(updatedBase)
                            } else {
                                val completedActivity = activity.copy(
                                    isCompleted = true,
                                    showInCalendar = false,
                                    lastModified = now
                                )
                                completedRepository.addCompletedActivity(completedActivity)
                                repository.deleteActivity(activityId)
                            }
                        }
                    }
                    
                    Log.d(TAG, "🔔 Processamento concluído com sucesso")
                    
                    // Enviar broadcast para atualizar a UI
                    if (activityId != null) {
                        val updateIntent = Intent("com.mss.thebigcalendar.ACTIVITY_COMPLETED")
                        updateIntent.putExtra("activity_id", activityId)
                        context.sendBroadcast(updateIntent)
                    }
                    
                } catch (e: Exception) {
                    Log.e(TAG, "❌ Erro ao marcar atividade como concluída via notificação", e)
                    // Em caso de erro, pelo menos cancelar a notificação
                    if (activityId != null) {
                        val notificationService = NotificationService(context)
                        notificationService.cancelNotification(activityId)
                    }
                }
            }
        }
    }
    
    /**
     * Reagenda todas as notificações após reinicialização do sistema
     */
    private fun scheduleAllNotificationsAfterBoot(context: Context) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val activityRepository = ActivityRepository(context)
                val notificationService = NotificationService(context)
                
                val activities = activityRepository.activities.first()
                
                activities.forEach { activity ->
                    if (activity.notificationSettings.isEnabled && 
                        activity.notificationSettings.notificationType != com.mss.thebigcalendar.data.model.NotificationType.NONE) {
                        
                        // Reagendar notificação
                        val notificationService = NotificationService(context)
                        notificationService.scheduleNotification(activity)
                        Log.d(TAG, "🔔 Notificação reagendada para: ${activity.title}")
                    }
                }
                
                Log.d(TAG, "🔔 Todas as notificações foram reagendadas após reinicialização")

                // Executar rollover de tarefas pendentes e agendar rollover de meia-noite
                RolloverManager.performRollover(context)
                RolloverManager.scheduleMidnightRollover(context)
                Log.d(TAG, "🔄 Rollover e agendamento de meia-noite executados após reinicialização")

                // Reagendar o backup automático
                val settingsRepository = SettingsRepository(context)
                val settings = settingsRepository.autoBackupSettings.first()
                if (settings.enabled) {
                    val backupScheduler = BackupScheduler(context)
                    backupScheduler.schedule(settings)
                    Log.d(TAG, "🔄 Backup automático reagendado após reinicialização")
                }
            } catch (e: Exception) {
                Log.e(TAG, "🔔 Erro ao reagendar notificações após reinicialização", e)
            }
        }
    }

    /**
     * Trata o disparo do alarme exato de meia-noite para executar o rollover
     */
    private fun handleMidnightRollover(context: Context) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                Log.d(TAG, "🌙 Recebido ACTION_MIDNIGHT_ROLLOVER - executando rollover")
                RolloverManager.performRollover(context)
            } catch (e: Exception) {
                Log.e(TAG, "❌ Erro ao executar rollover de meia-noite", e)
            } finally {
                RolloverManager.scheduleMidnightRollover(context)
                pendingResult.finish()
            }
        }
    }

    /**
     * Trata a alteração de data, hora ou fuso horário pelo sistema
     */
    private fun handleDateOrTimeChanged(context: Context) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                Log.d(TAG, "📅 Mudança de data/hora detectada - executando rollover")
                RolloverManager.performRollover(context)
            } catch (e: Exception) {
                Log.e(TAG, "❌ Erro ao processar mudança de data/hora no rollover", e)
            } finally {
                RolloverManager.scheduleMidnightRollover(context)
                pendingResult.finish()
            }
        }
    }

    /**
     * Calcula a próxima ocorrência para uma atividade recorrente horária
     * (Implementação idêntica à do CalendarViewModel)
     */
    private fun calculateNextHourlyOccurrence(activity: com.mss.thebigcalendar.data.model.Activity, currentDate: LocalDate, currentTime: LocalTime?): Pair<LocalDate, LocalTime?> {
        val recurrenceService = com.mss.thebigcalendar.service.RecurrenceService()
        
        // Gerar instâncias para os próximos 7 dias para encontrar a próxima ocorrência
        val startDate = currentDate.plusDays(1)
        val endDate = currentDate.plusDays(7)
        
        val recurringInstances = recurrenceService.generateRecurringInstances(
            activity, startDate, endDate
        )
        
        // Encontrar a primeira instância que não está excluída
        val nextInstance = recurringInstances.firstOrNull { instance ->
            val instanceDate = LocalDate.parse(instance.date)
            val instanceTime = instance.startTime
            val timeString = instanceTime?.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")) ?: "00:00"
            val instanceId = "${activity.id}_${instanceDate}_${timeString}"
            
            !activity.excludedInstances.contains(instanceId)
        }
        
        return if (nextInstance != null) {
            Pair(LocalDate.parse(nextInstance.date), nextInstance.startTime)
        } else {
            // Se não encontrar próxima instância, avançar para o próximo dia na mesma hora
            val nextDate = currentDate.plusDays(1)
            Pair(nextDate, currentTime)
        }
    }

    private fun handleAutoBackup(context: Context) {
        Log.d(TAG, "🔄 handleAutoBackup iniciado")
        val pendingResult = goAsync()
        
        CoroutineScope(Dispatchers.IO).launch {
            val settingsRepository = SettingsRepository(context)
            val notificationService = NotificationService(context)
            val googleAuthService = GoogleAuthService(context)

            try {
                val settings = settingsRepository.autoBackupSettings.first()
                if (settings.enabled) {
                    // 1. Mostrar notificação de progresso
                    withContext(Dispatchers.Main) {
                        notificationService.showAutoBackupInProgressNotification()
                    }

                    // 2. Executar o backup
                    val activityRepository = ActivityRepository(context)
                    val deletedActivityRepository = DeletedActivityRepository(context)
                    val completedActivityRepository = CompletedActivityRepository(context)

                    val backupService = BackupService(
                        context,
                        activityRepository,
                        deletedActivityRepository,
                        completedActivityRepository
                    )

                    val result = when (settings.backupType) {
                        BackupType.LOCAL -> {
                            val directoryUriString = settingsRepository.backupDirectoryUri.first()
                            if (!directoryUriString.isNullOrBlank()) {
                                backupService.createBackup(android.net.Uri.parse(directoryUriString), showNotification = false)
                            } else {
                                Result.failure(Exception(context.getString(com.mss.thebigcalendar.R.string.backup_error_local_dir_not_set)))
                            }
                        }
                        BackupType.CLOUD -> {
                            val account = googleAuthService.getLastSignedInAccount()
                            if (account != null) {
                                backupService.createCloudBackup(account, showNotification = false)
                            } else {
                                Result.failure(Exception(context.getString(com.mss.thebigcalendar.R.string.backup_error_google_account_not_connected)))
                            }
                        }
                    }

                    // 3. Remover notificação de progresso
                    withContext(Dispatchers.Main) {
                        notificationService.cancelAutoBackupInProgressNotification()
                    }

                    // 4. Mostrar notificação de sucesso/falha
                    withContext(Dispatchers.Main) {
                        if (result.isSuccess) {
                            notificationService.showAutoBackupSuccessNotification(
                                settings.backupType,
                                result.getOrNull() ?: ""
                            )
                            Log.d(TAG, "🔄 Backup automático executado com sucesso")
                        } else {
                            notificationService.showAutoBackupFailedNotification(
                                settings.backupType,
                                result.exceptionOrNull()?.message ?: context.getString(com.mss.thebigcalendar.R.string.unknown_error)
                            )
                            Log.e(TAG, "🔄 Falha ao executar backup automático: ${result.exceptionOrNull()?.message}")
                        }
                    }

                    // 5. Agendar a próxima ocorrência
                    val backupScheduler = BackupScheduler(context)
                    backupScheduler.scheduleNext(settings)
                }
            } catch (e: Exception) {
                Log.e(TAG, "❌ Erro geral durante o processamento do backup automático", e)
                try {
                    notificationService.cancelAutoBackupInProgressNotification()
                } catch (ignored: Exception) {}
            } finally {
                pendingResult.finish()
            }
        }
    }
}
