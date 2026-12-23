package com.personal.vehicleledger.ui.logs

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.vehicleledger.providers.OcrScanResult
import com.personal.vehicleledger.ui.MainViewModel
import kotlinx.coroutines.launch
import java.math.BigDecimal

/** What was read from an odometer picture. A null [value] means nothing could be read. */
class OdometerScan(val value: BigDecimal?)

/** Reads pictures for the fuel and cost forms. A result waits here if app lock covers the form meanwhile. */
class ScanViewModel(private val main: MainViewModel) : ViewModel() {
    var receipt by mutableStateOf<OcrScanResult?>(null)
    var odometer by mutableStateOf<OdometerScan?>(null)

    fun readReceipt(uri: Uri) {
        viewModelScope.launch {
            receipt = main.scanReceipt(uri)
            if (receipt == null) main.notify("Couldn't open the picture. Type the numbers in instead.")
        }
    }

    fun readOdometer(uri: Uri) {
        viewModelScope.launch { odometer = OdometerScan(main.scanOdometer(uri).second) }
    }
}
