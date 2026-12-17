package com.zerailem.filmciabi

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class FilmciabiPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(FilmciabiProvider())
    }
}
