package com.pranshulgg.weathermaster.core.network.sources.search.geonames



class GeoNamesTimezoneRepository constructor(private val api: GeoNamesTimezoneApi) {

    suspend fun getTimeZone(latitude: Double, longitude: Double): GeoNamesTimezoneItem? {
        val response = api.getTimezone(latitude, longitude)

        val body = response.body() ?: return null

        val domain = body.toDomain()

        return domain
    }
}