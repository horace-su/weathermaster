package com.pranshulgg.weathermaster

import android.content.Context
import com.pranshulgg.weathermaster.core.di.appModule
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

/**
 * Statically verifies that every definition in [appModule] can resolve all of its
 * constructor dependencies. Catches missing/misordered bindings without launching the app.
 *
 * [Context] is supplied externally at runtime via `androidContext()`, so it is declared as an
 * extra type here.
 */
class AppModuleTest {

    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun appModuleResolvesAllDependencies() {
        appModule.verify(
            extraTypes = listOf(Context::class)
        )
    }
}
