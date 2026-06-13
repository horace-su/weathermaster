package com.pranshulgg.weathermaster.feature.intro

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pranshulgg.weathermaster.core.model.domain.location.Location
import com.pranshulgg.weathermaster.data.repository.LocationsRepository
import kotlinx.coroutines.launch


class IntroScreenViewModel constructor(
    val locationsRepo: LocationsRepository
) : ViewModel() {

    fun saveDeviceLocation(location: Location) {
        viewModelScope.launch {
            locationsRepo.saveLocation(location)
        }
    }

}