package com.agroplan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun EmptyPlotsState(arabic: Boolean, onAddPlot: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AgroGlyph(AgroGlyphType.CROP, iconSize = 58.dp)
        Text(
            if (arabic) "لسه ما أضفتش أرض للمزرعة" else "No farm plots added yet",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Text(
            if (arabic) "ابدأ بإضافة أرضك عشان تسجل محاصيلها وخطط الري والمتابعة."
            else "Add a plot to record its crops, irrigation, and care plans.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FloatingActionButton(onClick = onAddPlot, shape = experienceCardShape(18.dp)) {
            Icon(Icons.Default.Add, contentDescription = if (arabic) "إضافة أول أرض" else "Add first plot")
        }
    }
}

@Composable
fun PlotSwitcher(
    plots: List<FarmPlot>,
    activePlotId: String?,
    arabic: Boolean,
    onManage: () -> Unit
) {
    val active = plots.firstOrNull { it.id == activePlotId } ?: return
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = experienceCardShape(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            AgroGlyph(AgroGlyphType.LOCATION, iconSize = 30.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (arabic) "الأرض الحالية" else "Current plot", style = MaterialTheme.typography.labelSmall)
                Text(active.displayName(arabic), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = onManage) {
                Text(if (arabic) "تبديل / إدارة" else "Switch / manage")
            }
        }
    }
}

@Composable
fun PlotNotebookDialog(
    plots: List<FarmPlot>,
    activePlotId: String?,
    arabic: Boolean,
    onSelect: (FarmPlot) -> Unit,
    onCreate: (String, String) -> Unit,
    onRename: (String, String, String) -> Unit,
    onDelete: (FarmPlot) -> Unit,
    onDismiss: () -> Unit
) {
    var editingId by remember(plots, activePlotId) { mutableStateOf<String?>(null) }
    var nameAr by remember(plots, activePlotId) { mutableStateOf("") }
    var nameEn by remember(plots, activePlotId) { mutableStateOf("") }
    var deleting by remember { mutableStateOf<FarmPlot?>(null) }

    fun edit(plot: FarmPlot) {
        editingId = plot.id
        nameAr = plot.nameAr
        nameEn = plot.nameEn
    }

    val title = if (arabic) "دفتر الأراضي" else "Farm plots"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(plots, key = { it.id }) { plot ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { onSelect(plot) },
                            colors = CardDefaults.cardColors(
                                containerColor = if (plot.id == activePlotId) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text(plot.nameAr, fontWeight = FontWeight.Bold)
                                Text(plot.nameEn, style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(onClick = { edit(plot) }) {
                                        Text(if (arabic) "تعديل الاسم" else "Rename")
                                    }
                                    TextButton(onClick = { deleting = plot }) {
                                        Text(if (arabic) "حذف الأرض" else "Delete")
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    if (editingId == null) {
                        if (arabic) "إضافة أرض جديدة" else "Add a plot"
                    } else if (arabic) "تعديل اسم الأرض" else "Rename plot",
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = nameAr,
                    onValueChange = { nameAr = it },
                    label = { Text(if (arabic) "الاسم بالعربي" else "Arabic name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = nameEn,
                    onValueChange = { nameEn = it },
                    label = { Text(if (arabic) "الاسم بالإنجليزي" else "English name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    enabled = nameAr.isNotBlank() || nameEn.isNotBlank(),
                    onClick = {
                        val currentId = editingId
                        if (currentId == null) onCreate(nameAr, nameEn)
                        else onRename(currentId, nameAr, nameEn)
                        editingId = null
                        nameAr = ""
                        nameEn = ""
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (editingId == null) {
                            if (arabic) "حفظ الأرض" else "Create plot"
                        } else if (arabic) "حفظ الاسم" else "Save name"
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(if (arabic) "إغلاق" else "Close")
            }
        }
    )

    deleting?.let { plot ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(if (arabic) "حذف الأرض؟" else "Delete plot?") },
            text = {
                Text(
                    if (arabic) "سيتم حذف ${plot.nameAr} وبياناتها المحلية فقط. لا يمكن التراجع."
                    else "Delete ${plot.nameEn} and only its local records? This cannot be undone."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(plot)
                    deleting = null
                }) { Text(if (arabic) "حذف" else "Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(if (arabic) "إلغاء" else "Cancel")
                }
            }
        )
    }
}
