package ir.miaad.optionheatmap

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.data.InstrumentRepository
import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.data.WatchlistRepository
import ir.miaad.optionheatmap.core.network.InstrumentSearchHit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
fun WatchlistScreen(
    items: List<WatchlistItem>,
    onClose: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var suggestions by remember { mutableStateOf<List<InstrumentSearchHit>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val repository = remember { InstrumentRepository() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(query) {
        val raw = query.trim()
        suggestions = emptyList()
        error = null
        warning = null
        searched = false
        if (raw.length < 2) {
            loading = false
            return@LaunchedEffect
        }
        delay(350)
        loading = true
        try {
            val result = repository.searchInstruments(raw)
            // مرتب‌سازی روی کل نتایج انجام شده؛ محدودیت ۸ مورد فقط در مرحله نمایش است.
            suggestions = result.hits.take(8)
            warning = result.warning
            searched = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "خطا در جست‌وجوی نماد"
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("واچ‌لیست", fontSize = 18.sp)
            TextButton(onClick = onClose) { Text("بازگشت") }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it; status = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("جست‌وجوی نماد یا نام شرکت") },
            singleLine = true
        )
        when {
            loading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator()
                Text("در حال جست‌وجو...")
            }
            error != null -> Text("خطا: $error")
            searched && suggestions.isEmpty() -> Text("نتیجه‌ای پیدا نشد")
            suggestions.isNotEmpty() -> LazyColumn(Modifier.weight(1f, fill = false)) {
                items(suggestions, key = { it.insCode }) { hit ->
                    Column(
                        Modifier.fillMaxWidth().clickable {
                            scope.launch {
                                val added = WatchlistRepository.add(hit.insCode, hit.symbol, hit.fullName)
                                status = if (added) "${hit.symbol} اضافه شد" else "${hit.symbol} قبلاً در واچ‌لیست است"
                                if (added) query = ""
                            }
                        }.padding(vertical = 8.dp)
                    ) {
                        Text(hit.symbol, fontSize = 14.sp)
                        Text(hit.fullName, fontSize = 11.sp)
                        hit.expiry?.let { Text("سررسید: $it", fontSize = 10.sp) }
                    }
                }
            }
        }
        warning?.let { Text(it, fontSize = 10.sp) }
        status?.let { Text(it, fontSize = 12.sp) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("نمادهای من (${items.size})")
            TextButton(enabled = items.isNotEmpty(), onClick = { confirmClear = true }) { Text("پاک کردن کل لیست") }
        }
        if (items.isEmpty()) {
            Text("واچ‌لیست خالی است. برای شروع نماد جست‌وجو و انتخاب کن.")
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(items, key = { it.insCode }) { item ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(item.symbol, fontSize = 14.sp)
                            Text(item.fullName, fontSize = 10.sp)
                            Text(if (item.enabled) "رصد فعال" else "رصد متوقف", fontSize = 10.sp)
                        }
                        Switch(checked = item.enabled, onCheckedChange = { enabled ->
                            scope.launch { WatchlistRepository.setEnabled(item.insCode, enabled) }
                        })
                        TextButton(onClick = { scope.launch { WatchlistRepository.remove(item.insCode) } }) { Text("حذف") }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("پاک کردن واچ‌لیست؟") },
            text = { Text("تمام نمادهای فهرست حذف می‌شوند. این کار قابل بازگشت نیست.") },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        val cleared = WatchlistRepository.clear()
                        confirmClear = false
                        status = if (cleared) "واچ‌لیست پاک شد" else "پاک کردن واچ‌لیست ناموفق بود"
                    }
                }) { Text("پاک کن") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("انصراف") } }
        )
    }
}
