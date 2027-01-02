package com.personal.vehicleledger.ui.trips

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.InputDialog
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.pvl.domain.WorkRule
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

@SuppressLint("MissingPermission")
private fun loadPairedBtDevices(context: Context): List<Pair<String, String>> {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        ActivityCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
    ) {
        return emptyList()
    }
    return runCatching {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        mgr?.adapter?.bondedDevices?.map { d -> (d.name ?: "Bluetooth Device") to d.address }.orEmpty()
    }.getOrDefault(emptyList())
}

@Composable
internal fun TripAutomationDialog(
    vm: MainViewModel,
    state: MainUiState,
    vehicleId: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val schedules by vm.workSchedulesFlow.collectAsState()
    var tab by remember { mutableIntStateOf(0) }

    var btGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ActivityCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        )
    }
    val btPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        btGranted = granted
    }
    // The offer to start a trip is a notification, so without this nothing would show.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) vm.notify("Allow notifications for MotoLedger, or it can't offer to start a trip.")
    }
    val pairedDevices = remember(btGranted) {
        if (!btGranted) emptyList() else loadPairedBtDevices(context)
    }

    var btAddress by remember { mutableStateOf("") }
    var btLabel by remember { mutableStateOf("") }
    var disconnectPolicy by remember { mutableStateOf("STOP") }

    var selectedDays by remember {
        mutableStateOf(setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY))
    }
    var startHourText by remember { mutableStateOf("9") }
    var startMinText by remember { mutableStateOf("0") }
    var endHourText by remember { mutableStateOf("18") }
    var endMinText by remember { mutableStateOf("0") }
    var workCatId by remember(state.tripCategories) {
        mutableStateOf(
            state.tripCategories.firstOrNull { it.name.contains("work", true) || it.name.contains("business", true) }?.id
                ?: state.tripCategories.firstOrNull()?.id.orEmpty()
        )
    }

    InputDialog(
        title = "Auto-Trip Automation",
        onDismissRequest = onDismiss,
        spacing = 10.dp,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    ) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Bluetooth (${state.bluetoothBindings.size})") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Work Hours (${schedules.size})") })
        }
        if (tab == 0) {
            Text("When your vehicle's Bluetooth connects, a notification offers to start the trip. When it disconnects, the trip stops or pauses by itself.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!btGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SecondaryButton(onClick = { btPermLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Grant Bluetooth Access to Pick Paired Device")
                }
            } else if (pairedDevices.isNotEmpty()) {
                Text("Paired Devices", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pairedDevices.forEach { (name, addr) ->
                        FilterChip(
                            selected = btAddress == addr,
                            onClick = { btAddress = addr; btLabel = name },
                            label = { Text(name) },
                        )
                    }
                }
            }
            OutlinedTextField(value = btAddress, onValueChange = { btAddress = it }, label = { Text("Device MAC Address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = btLabel, onValueChange = { btLabel = it }, label = { Text("Label (e.g. Car Audio)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = disconnectPolicy == "STOP", onClick = { disconnectPolicy = "STOP" }, label = { Text("On Disconnect: Stop") })
                FilterChip(selected = disconnectPolicy == "PAUSE", onClick = { disconnectPolicy = "PAUSE" }, label = { Text("Pause") })
            }
            PrimaryButton(
                onClick = {
                    vm.saveBluetoothBinding(vehicleId, btAddress, btLabel, disconnectPolicy)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    btAddress = ""; btLabel = ""
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Add Bluetooth Trigger") }
            state.bluetoothBindings.forEach { b ->
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(b.label ?: b.associationKey, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("${b.associationKey} • ${b.disconnectPolicy}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = b.enabled == 1, onCheckedChange = { vm.toggleBluetoothBinding(b, it) })
                        IconButton(onClick = { vm.deleteBluetoothBinding(b.id) }) { Icon(Icons.Default.Delete, contentDescription = "Delete") }
                    }
                }
            }
        } else {
            Text("Trips started within work windows automatically classify with the selected category.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DayOfWeek.entries.forEach { day ->
                    FilterChip(
                        selected = day in selectedDays,
                        onClick = { selectedDays = if (day in selectedDays) selectedDays - day else selectedDays + day },
                        label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.US)) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = startHourText, onValueChange = { startHourText = it }, label = { Text("Start Hr") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(value = startMinText, onValueChange = { startMinText = it }, label = { Text("Min") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(value = endHourText, onValueChange = { endHourText = it }, label = { Text("End Hr") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(value = endMinText, onValueChange = { endMinText = it }, label = { Text("Min") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.tripCategories.forEach { c ->
                    FilterChip(selected = workCatId == c.id, onClick = { workCatId = c.id }, label = { Text(c.name) })
                }
            }
            PrimaryButton(
                onClick = {
                    val sh = (startHourText.toIntOrNull() ?: 9).coerceIn(0, 23)
                    val sm = (startMinText.toIntOrNull() ?: 0).coerceIn(0, 59)
                    val eh = (endHourText.toIntOrNull() ?: 18).coerceIn(0, 23)
                    val em = (endMinText.toIntOrNull() ?: 0).coerceIn(0, 59)
                    if (workCatId.isNotBlank()) {
                        vm.saveWorkSchedule(vehicleId, workCatId, WorkRule.maskOf(selectedDays), sh * 60 + sm, eh * 60 + em)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Add Work Schedule") }
            val catMap = state.tripCategories.associateBy { it.id }
            schedules.forEach { ws ->
                val days = WorkRule.daysOf(ws.dayMask).joinToString(",") { it.getDisplayName(TextStyle.SHORT, Locale.US) }
                val win = "%02d:%02d–%02d:%02d".format(ws.startMinute / 60, ws.startMinute % 60, ws.endMinute / 60, ws.endMinute % 60)
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(catMap[ws.categoryId]?.name ?: ws.categoryId, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("$days • $win", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = ws.active == 1, onCheckedChange = { vm.toggleWorkSchedule(ws, it) })
                        IconButton(onClick = { vm.deleteWorkSchedule(ws.id) }) { Icon(Icons.Default.Delete, contentDescription = "Delete") }
                    }
                }
            }
        }
    }
}
