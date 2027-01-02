package com.agroplan

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun OfficialSourceRegistryDialog(context: Context, arabic: Boolean, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    fun tr(ar: String, en: String) = if (arabic) ar else en
    var refresh by remember { mutableStateOf(0) }
    val sources = remember(refresh) { OfficialSourceRegistry.sources(context) }
    val urls = remember(refresh) { mutableStateListOf<String>().apply { addAll(sources.map { it.url }) } }
    val feeds = remember(refresh) { mutableStateListOf<String>().apply { addAll(sources.map { it.feedUrl }) } }
    val enabled = remember(refresh) { mutableStateListOf<Boolean>().apply { addAll(sources.map { it.enabled }) } }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("مصادر الإرشاد الرسمية", "Official extension sources"), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    tr(
                        "لا تُقبل التحديثات إلا من HTTPS على النطاقات الرسمية المسجلة. عنوان موجز التحديث اختياري؛ يظل مغلقاً حتى تضيفه وتفعّله بنفسك.",
                        "Updates are accepted only from HTTPS on registered official domains. A JSON feed is optional and stays off until you configure and enable it."
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
                sources.forEachIndexed { index, source ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(source.name, fontWeight = FontWeight.Bold)
                            Text(tr("النطاق المسموح: ${source.allowedHost}", "Allowed host: ${source.allowedHost}"), style = MaterialTheme.typography.labelSmall)
                            OutlinedTextField(
                                value = urls[index],
                                onValueChange = { urls[index] = it },
                                label = { Text(tr("رابط المصدر", "Source URL")) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = feeds[index],
                                onValueChange = { feeds[index] = it },
                                label = { Text(tr("رابط موجز JSON رسمي (اختياري)", "Official JSON feed URL (optional)")) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(tr("تفعيل المراجعة", "Enable review"), style = MaterialTheme.typography.labelMedium)
                                    Switch(checked = enabled[index], onCheckedChange = { enabled[index] = it })
                                }
                                TextButton(
                                    onClick = {
                                        error = false
                                        status = ""
                                        scope.launch {
                                            try {
                                                val timestamp = withContext(Dispatchers.IO) {
                                                    OfficialSourceRegistry.checkOfficialUrl(
                                                        urls[index].trim(),
                                                        source.allowedHost
                                                    )
                                                }
                                                OfficialSourceRegistry.setSource(
                                                    context, source.id, urls[index], feeds[index], enabled[index]
                                                )
                                                OfficialSourceRegistry.saveCheck(context, source.id, "HTTPS verified")
                                                status = tr(
                                                    "تم التحقق من اتصال المصدر في ${AgroBrain.formatTime(timestamp)}.",
                                                    "Source connection verified at ${AgroBrain.formatTime(timestamp)}."
                                                )
                                                refresh++
                                            } catch (e: Exception) {
                                                status = tr(
                                                    "تعذر التحقق: ${e.localizedMessage ?: e.javaClass.simpleName}",
                                                    "Verification failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
                                                )
                                                error = true
                                            }
                                        }
                                    }
                                ) { Text(tr("تحقق وحفظ", "Verify and save")) }
                            }
                            if (source.lastCheckedAt > 0L) {
                                Text(
                                    tr(
                                        "آخر فحص: ${AgroBrain.formatTime(source.lastCheckedAt)} — ${source.lastCheckStatus}",
                                        "Last check: ${AgroBrain.formatTime(source.lastCheckedAt)} — ${source.lastCheckStatus}"
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (!OfficialSourceRegistry.isAllowedHttpsUrl(urls[index], source.allowedHost)) {
                                Text(
                                    tr(
                                        "الرابط الحالي خارج النطاق الموثوق أو لا يستخدم HTTPS.",
                                        "This URL is not on the trusted host or does not use HTTPS."
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                if (status.isNotBlank()) {
                    Text(
                        status,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    tr(
                        "إتاحة المصدر أو نجاح اتصال HTTPS لا تعني اعتماد كل توصية؛ كل تغيير يظل منتظراً لمراجعتك وموافقتك.",
                        "An available source or successful HTTPS connection does not validate every recommendation; changes still require your review and approval."
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("إغلاق", "Close")) } },
        shape = RoundedCornerShape(24.dp)
    )
}
@Composable
fun FarmLearningDialog(
    context: Context,
    plots: List<FarmPlot>,
    initialPlotId: String?,
    arabic: Boolean,
    onDismiss: () -> Unit
) {
    var selectedPlotId by remember { mutableStateOf(initialPlotId ?: plots.firstOrNull()?.id.orEmpty()) }
    var refresh by remember { mutableStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    val plotContext = selectedPlotId.takeIf(String::isNotBlank)?.let { PlotStore.inPlot(context, it) }
    val items = remember(selectedPlotId, refresh) { plotContext?.let(FarmLearningStore::all).orEmpty().asReversed() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (arabic) "تعلّم التطبيق لهذه الأرض" else "Learning for this plot", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    plots.forEach { plot ->
                        FilterChip(
                            selected = plot.id == selectedPlotId,
                            onClick = { selectedPlotId = plot.id },
                            label = { Text(if (arabic) plot.nameAr else plot.nameEn, maxLines = 1) }
                        )
                    }
                }
                Text(
                    if (arabic) "تُحفظ الملاحظات والنتائج محلياً لكل أرض؛ ولا تتحول الملاحظات غير الموثقة إلى وصفة أو جرعة."
                    else "Observations stay local to each plot; unverified notes never become pesticide or dosage advice.",
                    style = MaterialTheme.typography.bodySmall
                )
                if (items.isEmpty()) {
                    Text(
                        if (arabic) "لا توجد نتائج متابعة محفوظة لهذه الأرض بعد."
                        else "No follow-up outcomes have been saved for this plot.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                items.forEach { item ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("${item.cropId} — ${item.topic}", fontWeight = FontWeight.SemiBold)
                            Text(item.outcome, style = MaterialTheme.typography.bodySmall)
                            if (item.weather.isNotBlank()) {
                                Text(
                                    "${if (arabic) "الطقس" else "Weather"}: ${item.weather}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (item.verifiedTreatment.isNotBlank() &&
                                item.sourceStatus == KnowledgeVerification.OFFICIAL_VERIFIED
                            ) {
                                Text(
                                    "${if (arabic) "معاملة موثقة" else "Verified treatment"}: ${item.verifiedTreatment}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Text(
                                AgroBrain.formatTime(item.createdAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (confirmClear) {
                    Text(
                        if (arabic) "سيُحذف سجل التعلم لهذه الأرض فقط."
                        else "Only this plot's learning log will be cleared.",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = items.isNotEmpty(),
                onClick = {
                    if (confirmClear) {
                        plotContext?.let(FarmLearningStore::clear)
                        refresh++
                        confirmClear = false
                    } else confirmClear = true
                }
            ) {
                Text(
                    if (arabic) {
                        if (confirmClear) "تأكيد الحذف" else "مسح سجل هذه الأرض"
                    } else {
                        if (confirmClear) "Confirm delete" else "Clear this plot's log"
                    }
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (arabic) "إغلاق" else "Close") } },
        shape = RoundedCornerShape(24.dp)
    )
}

@Composable
fun FarmNotificationDialog(
    items: List<FarmNotificationItem>,
    plotNames: Map<String, String>,
    arabic: Boolean,
    onSelect: (FarmNotificationItem) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (arabic) "مركز التنبيهات" else "Notification center", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (items.isEmpty()) {
                    Text(if (arabic) "لا توجد تنبيهات حالياً." else "There are no notifications.")
                }
                items.forEach { item ->
                    OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onSelect(item) }
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    when (item.type) {
                                        "weather" -> if (arabic) "🌤 الطقس" else "🌤 Weather"
                                        "follow_up" -> if (arabic) "🌿 متابعة الرش" else "🌿 Spray follow-up"
                                        "outbreak" -> if (arabic) "⚠ بلاغ تفشٍ من مصدر رسمي" else "⚠ Official-source outbreak report"
                                        else -> if (arabic) "📚 تحديث رسمي للمراجعة" else "📚 Official-source update (review required)"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                                if (item.unread) Text("●", color = MaterialTheme.colorScheme.primary)
                            }
                            Text(
                                "${plotNames[item.plotId].orEmpty()} • ${item.title}",
                                style = MaterialTheme.typography.labelMedium
                            )
                            if (item.body.isNotBlank()) Text(item.body, style = MaterialTheme.typography.bodySmall)
                            Text(
                                AgroBrain.formatTime(item.createdAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (arabic) "إغلاق" else "Close") } },
        shape = RoundedCornerShape(24.dp)
    )
}
