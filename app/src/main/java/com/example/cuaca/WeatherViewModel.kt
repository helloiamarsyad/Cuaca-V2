package com.example.cuaca

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class WeatherViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    val firstRun = store.last == null

    var place by mutableStateOf(store.last ?: Place("Jakarta", -6.2146, 106.8451, "DKI Jakarta, Indonesia"))
        private set
    var weather by mutableStateOf<Weather?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var fahrenheit by mutableStateOf(store.fahrenheit)
        private set
    var windMs by mutableStateOf(store.windMs)
        private set
    var rainAlert by mutableStateOf(store.rainAlert)
        private set
    var favorites by mutableStateOf(store.places)
        private set
    var results by mutableStateOf<List<Place>>(emptyList())
        private set

    private var searchJob: Job? = null

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            loading = true
            error = null
            try {
                weather = Api.weather(place)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Gagal memuat data. Cek koneksi internet."
            }
            loading = false
        }
    }

    fun select(p: Place) {
        place = p
        store.last = p
        WeatherWidget.requestUpdate(getApplication<Application>())
        refresh()
    }

    fun setUnit(f: Boolean) {
        fahrenheit = f
        store.fahrenheit = f
    }

    fun switchRainAlert(on: Boolean) {
        rainAlert = on
        store.rainAlert = on
        val ctx = getApplication<Application>()
        if (on) RainScheduler.enable(ctx) else RainScheduler.disable(ctx)
    }

    fun toggleWind() {
        windMs = !windMs
        store.windMs = windMs
    }

    fun toggleFavorite() {
        val same = { x: Place -> x.lat == place.lat && x.lon == place.lon }
        favorites = if (favorites.any(same)) favorites.filterNot(same) else favorites + place
        store.places = favorites
    }

    fun search(q: String) {
        searchJob?.cancel()
        if (q.trim().length < 2) {
            results = emptyList()
            return
        }
        searchJob = viewModelScope.launch {
            delay(350) // debounce
            results = try {
                Api.search(q.trim())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
        }
    }

    fun useGps() {
        viewModelScope.launch {
            loading = true
            val ctx = getApplication<Application>()
            val loc = currentLocation(ctx)
            if (loc == null) {
                error = "Lokasi tidak tersedia. Pastikan GPS aktif."
                loading = false
                return@launch
            }
            val name = placeName(ctx, loc.latitude, loc.longitude) ?: "Lokasi saya"
            select(Place(name, loc.latitude, loc.longitude, "Lokasi saat ini"))
        }
    }
}
