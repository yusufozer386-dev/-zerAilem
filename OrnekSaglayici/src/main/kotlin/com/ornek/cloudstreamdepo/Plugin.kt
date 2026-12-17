package com.ornek.cloudstreamdepo

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class DepoAnaPlugin : Plugin() {
    override fun load(context: Context) {
        // Eklenen tüm sağlayıcılar otomatik olarak kaydedilir (2 kaynak)
        registerMainAPI(AcikSinemaArsiviProvider())
        registerMainAPI(YusufTvProvider())
        registerMainAPI(YousufeProvider())
        registerMainAPI(FilmciabiProvider())
    }
}
