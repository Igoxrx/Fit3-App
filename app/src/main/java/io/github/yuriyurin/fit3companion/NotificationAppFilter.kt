package io.github.yuriyurin.fit3companion

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.yuriyurin.fit3companion.ble.Fit3NotificationListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Filtro de apps: com ele ligado, só as notificações dos apps marcados vão para a Fit3.
 *
 * Fica salvo nas mesmas preferências "fit3_notifications" que o resto das notificações:
 * "filter_enabled" (liga/desliga) e "allowed_packages" (os pacotes marcados, por exemplo
 * io.heckel.ntfy). O Fit3NotificationListener lê os dois a cada notificação.
 */
object NotificationAppFilter {
    private const val PREFS = "fit3_notifications"
    private const val ENABLED = "filter_enabled"
    private const val ALLOWED = "allowed_packages"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ENABLED, false)

    fun allowed(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(ALLOWED, emptySet()).orEmpty()

    /** true se a notificação deste app pode ir para a pulseira. */
    fun permits(context: Context, packageName: String): Boolean =
        !isEnabled(context) || packageName in allowed(context)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(ENABLED, enabled).apply()
        Fit3NotificationListener.active?.resyncToWatch()
    }

    fun setAllowed(context: Context, packages: Set<String>) {
        // Sempre um Set novo: o Android não salva direito se for o mesmo objeto alterado
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet(ALLOWED, HashSet(packages)).apply()
        Fit3NotificationListener.active?.resyncToWatch()
    }
}

private data class InstalledApp(val packageName: String, val label: String)

/** Apps que aparecem na gaveta do celular, em ordem alfabética, sem o próprio Fit3 App. */
private fun launchableApps(context: Context): List<InstalledApp> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
        .filter { it.packageName != context.packageName }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

@Composable
fun NotificationAppFilterCard() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(NotificationAppFilter.isEnabled(context)) }
    var allowed by remember { mutableStateOf(NotificationAppFilter.allowed(context)) }
    var search by remember { mutableStateOf("") }
    // Ler os apps instalados demora um pouco: faz fora da tela (Dispatchers.IO)
    val apps by produceState(initialValue = emptyList<InstalledApp>()) {
        value = withContext(Dispatchers.IO) { launchableApps(context) }
    }

    Card {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Só apps escolhidos", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = enabled, onCheckedChange = {
                    enabled = it
                    NotificationAppFilter.setEnabled(context, it)
                })
            }
            Text(
                if (enabled) "Só as notificações dos apps marcados vão para a Fit3 (${allowed.size} marcado(s))."
                else "Desligado: as notificações de todos os apps vão para a Fit3.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (enabled) {
                OutlinedTextField(
                    value = search, onValueChange = { search = it },
                    label = { Text("Buscar app") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (apps.isEmpty()) Text("Carregando apps...", style = MaterialTheme.typography.bodySmall)
                // Marcados primeiro, para ver logo o que está liberado
                val visible = apps
                    .filter { search.isBlank() || it.label.contains(search, ignoreCase = true) }
                    .sortedByDescending { it.packageName in allowed }
                visible.forEach { app ->
                    val checked = app.packageName in allowed
                    val toggle = {
                        allowed = if (checked) allowed - app.packageName else allowed + app.packageName
                        NotificationAppFilter.setAllowed(context, allowed)
                    }
                    Row(
                        Modifier.fillMaxWidth().clickable { toggle() },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { toggle() })
                        Column {
                            Text(app.label, style = MaterialTheme.typography.bodyLarge)
                            Text(app.packageName, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
