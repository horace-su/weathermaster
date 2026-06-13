package com.pranshulgg.weathermaster.data.provider

import com.pranshulgg.weathermaster.core.model.sources.WeatherSource
import com.pranshulgg.weathermaster.core.network.sources.weather.nws.NwsRepository
import com.pranshulgg.weathermaster.core.network.sources.weather.openmeteo.OpenMeteoRepository
import com.pranshulgg.weathermaster.data.repository.WeatherRepository

class WeatherRepositoryProvider constructor(
    private val openMeteoRepo: OpenMeteoRepository,
    private val nwsRepo: NwsRepository
) {

    fun getRepository(source: WeatherSource): WeatherRepository {
        return when (source) {
            WeatherSource.OPEN_METEO -> openMeteoRepo
            WeatherSource.NWS -> nwsRepo
        }
    }

}