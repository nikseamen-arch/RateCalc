package app.ratecal.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.ratecal.RateCalApp
import app.ratecal.data.Appearance
import app.ratecal.data.CurrencyPair
import app.ratecal.data.DisplayFormat
import app.ratecal.data.RateSource
import app.ratecal.data.RefreshPolicy
import app.ratecal.data.DeviceCalendar
import app.ratecal.data.EventsPrefs
import app.ratecal.data.EventsRepository
import app.ratecal.data.WidgetKind
import app.ratecal.data.WidgetLook
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class RateCalViewModel(private val app: RateCalApp) : ViewModel() {
    val state = app.repository.state
    private val calendarsState = MutableStateFlow<List<DeviceCalendar>>(emptyList())
    val calendars: StateFlow<List<DeviceCalendar>> = calendarsState

    fun reloadCalendars() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { calendarsState.value = runCatching { EventsRepository.calendars(app) }.getOrDefault(emptyList()) }
    }

    fun setPairs(pairs: List<CurrencyPair>) {
        viewModelScope.launch { app.repository.setPairs(pairs) }
    }

    fun setAppearance(appearance: Appearance) {
        viewModelScope.launch { app.repository.setAppearance(appearance) }
    }

    fun setLook(kind: WidgetKind, look: WidgetLook) {
        viewModelScope.launch { app.repository.setLook(kind, look) }
    }

    fun setSource(source: RateSource) {
        viewModelScope.launch { app.repository.setSource(source) }
    }

    fun setSourceEnabled(source: RateSource, enabled: Boolean) {
        viewModelScope.launch { app.repository.setSourceEnabled(source, enabled) }
    }

    fun setFormat(format: DisplayFormat) {
        viewModelScope.launch { app.repository.setFormat(format) }
    }

    fun setPolicy(policy: RefreshPolicy) {
        viewModelScope.launch { app.repository.setPolicy(policy) }
    }

    fun setEvents(events: EventsPrefs) {
        viewModelScope.launch {
            app.repository.setEvents(events)
            if (calendarsState.value.isEmpty()) reloadCalendars()
        }
    }
    fun refresh() {
        viewModelScope.launch { app.repository.refresh() }
    }

    companion object {
        fun factory(app: RateCalApp): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    RateCalViewModel(app) as T
            }
    }
}
