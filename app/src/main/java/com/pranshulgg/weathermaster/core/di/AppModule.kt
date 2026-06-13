package com.pranshulgg.weathermaster.core.di

import com.pranshulgg.weathermaster.core.network.sources.airquality.openmeteo.OpenMeteoAqiApi
import com.pranshulgg.weathermaster.core.network.sources.airquality.openmeteo.OpenMeteoAqiRepository
import com.pranshulgg.weathermaster.core.network.sources.search.geonames.GeoNamesSearchApi
import com.pranshulgg.weathermaster.core.network.sources.search.geonames.GeoNamesSearchRepository
import com.pranshulgg.weathermaster.core.network.sources.search.geonames.GeoNamesTimezoneApi
import com.pranshulgg.weathermaster.core.network.sources.search.geonames.GeoNamesTimezoneRepository
import com.pranshulgg.weathermaster.core.network.sources.search.openmeteo.OpenMeteoSearchApi
import com.pranshulgg.weathermaster.core.network.sources.search.openmeteo.OpenMeteoSearchRepository
import com.pranshulgg.weathermaster.core.network.sources.weather.nws.NwsApi
import com.pranshulgg.weathermaster.core.network.sources.weather.nws.NwsRepository
import com.pranshulgg.weathermaster.core.network.sources.weather.openmeteo.OpenMeteoApi
import com.pranshulgg.weathermaster.core.network.sources.weather.openmeteo.OpenMeteoRepository
import com.pranshulgg.weathermaster.data.local.WeatherMasterDatabase
import com.pranshulgg.weathermaster.data.provider.SearchRepositoryProvider
import com.pranshulgg.weathermaster.data.provider.WeatherRepositoryProvider
import com.pranshulgg.weathermaster.data.repository.LocationsRepository
import com.pranshulgg.weathermaster.data.repository.WeatherBlocksRepository
import com.pranshulgg.weathermaster.data.repository.WeatherDataReconcilerRepository
import com.pranshulgg.weathermaster.data.repository.WeatherUnitsRepository
import com.pranshulgg.weathermaster.feature.daily.DailyScreenViewModel
import com.pranshulgg.weathermaster.feature.intro.IntroScreenViewModel
import com.pranshulgg.weathermaster.feature.locations.LocationsScreenViewModel
import com.pranshulgg.weathermaster.feature.main.MainScreenViewModel
import com.pranshulgg.weathermaster.feature.search.SearchScreenViewModel
import com.pranshulgg.weathermaster.feature.settings.SettingsScreenViewModel
import com.pranshulgg.weathermaster.feature.shared.WeatherViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.viewmodel.dsl.viewModelOf
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val appModule = module {

    // ---- Database & DAOs (factory methods → lambda) ----
    single { WeatherMasterDatabase.getInstance(androidContext()) }
    single { get<WeatherMasterDatabase>().locationsDao() }
    single { get<WeatherMasterDatabase>().weatherDao() }
    single { get<WeatherMasterDatabase>().weatherUnitsDao() }
    single { get<WeatherMasterDatabase>().weatherBlocksDao() }
    single { get<WeatherMasterDatabase>().airQualityDao() }
    single { get<WeatherMasterDatabase>().nwsDao() }

    // ---- Network APIs (factory methods → lambda) ----
    single { OpenMeteoApi.create() }
    single { OpenMeteoSearchApi.create() }
    single { GeoNamesSearchApi.create() }
    single { GeoNamesTimezoneApi.create() }
    single { OpenMeteoAqiApi.create() }
    single { NwsApi.create() }

    // ---- Repositories (constructor DSL → introspectable by verify()) ----
    singleOf(::OpenMeteoRepository)
    singleOf(::NwsRepository)
    singleOf(::LocationsRepository)
    singleOf(::WeatherUnitsRepository)
    singleOf(::WeatherBlocksRepository)
    singleOf(::OpenMeteoSearchRepository)
    singleOf(::GeoNamesSearchRepository)
    singleOf(::GeoNamesTimezoneRepository)
    singleOf(::OpenMeteoAqiRepository)
    singleOf(::WeatherDataReconcilerRepository)

    // ---- Providers ----
    singleOf(::WeatherRepositoryProvider)
    singleOf(::SearchRepositoryProvider)

    // ---- ViewModels ----
    viewModelOf(::WeatherViewModel)
    viewModelOf(::MainScreenViewModel)
    viewModelOf(::DailyScreenViewModel)
    viewModelOf(::SearchScreenViewModel)
    viewModelOf(::LocationsScreenViewModel)
    viewModelOf(::SettingsScreenViewModel)
    viewModelOf(::IntroScreenViewModel)
}
