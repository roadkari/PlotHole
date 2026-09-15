package com.app.plothole.engine

import android.content.res.AssetManager

object AiEngine {
    init {
        System.loadLibrary("plothole")
    }

    external fun initModel(assetManager: AssetManager): Boolean
    external fun predict(features: FloatArray, speedKmh: Float): Int
    external fun getH3Hexagon(lat: Double, lng: Double, res: Int): String
}